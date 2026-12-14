
package com.insurance.quotation.service.approval;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.entity.RequestApproval;
import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.User;
import com.insurance.quotation.entity.enums.ApprovalStatus;
import com.insurance.quotation.entity.enums.UserRole;
import com.insurance.quotation.repository.QuotationRepository;
import com.insurance.quotation.repository.QuotationRequestRepository;
import com.insurance.quotation.repository.RequestApprovalRepository;
import com.insurance.quotation.repository.UserRepository;

@Service
public class RequestApprovalService {

    private static final Logger log =
            LoggerFactory.getLogger(RequestApprovalService.class);

    private final RequestApprovalRepository approvalRepository;
    private final QuotationRequestRepository requestRepository;
    private final QuotationRepository quotationRepository;
    private final UserRepository userRepository;

    public RequestApprovalService(
            RequestApprovalRepository approvalRepository,
            QuotationRequestRepository requestRepository,
            QuotationRepository quotationRepository,
            UserRepository userRepository) {

        this.approvalRepository = approvalRepository;
        this.requestRepository = requestRepository;
        this.quotationRepository = quotationRepository;
        this.userRepository = userRepository;
    }

    /**
     * Returns the total pending count across all three internal
     * approval stages.
     */
    @Transactional(readOnly = true)
    public long getGlobalPendingApprovalCount() {

        // Stage 1: Client accepted, but Viewer has not submitted to Admin.
        long waitingForFirstApproval =
                requestRepository.countEligibleInitialViewerSubmissions(
                        UserRole.VIEWER);

        // Stages 2 and 3: Already submitted and still PENDING.
        long waitingForAdminOrFinalApproval =
                approvalRepository.countDistinctPendingQuotationRequests(
                        ApprovalStatus.PENDING);

        long totalPending =
                waitingForFirstApproval + waitingForAdminOrFinalApproval;

        // Diagnostic log to identify which stage contributes to the count.
        log.info(
                "GLOBAL PENDING COUNT | First Approval: {} | Admin/Final Approval: {} | Total: {}",
                waitingForFirstApproval,
                waitingForAdminOrFinalApproval,
                totalPending
        );

        return totalPending;
    }

    /**
     * Returns all approval workflow records for the staff
     * Quotation Requests page.
     *
     * The repository findAll() method uses an EntityGraph to load
     * decidedBy and the other required relationships.
     */
    @Transactional(readOnly = true)
    public List<RequestApproval> getAllApprovalWorkflows(
            String loggedInEmail) {

        // Validate that the logged-in user exists.
        findUser(loggedInEmail);

        return approvalRepository.findAll().stream()
                .sorted(Comparator.comparing(
                        RequestApproval::getRequestedAt,
                        Comparator.nullsLast(
                                Comparator.reverseOrder())))
                .toList();
    }

    /**
     * Returns requests eligible for the initial Viewer Approval stage.
     */
    @Transactional(readOnly = true)
    public List<QuotationRequest> getEligibleRequestsForViewer(
            String loggedInEmail) {

        User viewer = findUser(loggedInEmail);

        if (viewer.getRole() != UserRole.VIEWER) {
            throw new SecurityException(
                    "Only Viewers can view eligible approval requests");
        }

        List<QuotationRequest> assignedRequests =
                requestRepository.findByAssignedTo_IdOrderByCreatedAtDesc(
                        viewer.getId());

        return assignedRequests.stream()
                .filter(request -> {

                    Long requestId = request.getId();

                    boolean alreadySubmitted =
                            approvalRepository.existsByQuotationRequest_Id(
                                    requestId);

                    if (alreadySubmitted) {
                        return false;
                    }

                    Quotation latestQuotation = quotationRepository
                            .findFirstByQuotationRequestIdOrderByVersionNoDesc(
                                    requestId)
                            .orElse(null);

                    return latestQuotation != null
                            && latestQuotation.getResponseStatus() != null
                            && "ACCEPTED".equalsIgnoreCase(
                                    latestQuotation.getResponseStatus().trim());
                })
                .toList();
    }

    /**
     * The assigned Viewer submits the request.
     * The system automatically assigns the least-loaded Admin.
     */
    @Transactional
    public RequestApproval submitForApproval(
            Long requestId,
            String loggedInEmail) {

        User viewer = findUser(loggedInEmail);

        if (viewer.getRole() != UserRole.VIEWER) {
            throw new SecurityException(
                    "Only Viewers can submit approval requests");
        }

        QuotationRequest request = requestRepository.findById(requestId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Quotation request not found"));

        if (request.getAssignedTo() == null
                || !request.getAssignedTo().getId().equals(viewer.getId())) {

            throw new SecurityException(
                    "You are not assigned to this quotation request");
        }

        validateClientAcceptedLatestQuotation(requestId);

        boolean alreadySubmitted =
                approvalRepository.existsByQuotationRequest_Id(requestId);

        if (alreadySubmitted) {
            throw new IllegalStateException(
                    "This quotation request has already been submitted for approval");
        }

        RequestApproval approval = new RequestApproval();
        approval.setQuotationRequest(request);
        approval.setRequestedBy(viewer);
        approval.setAssignedAdmin(getLeastLoadedAdmin());
        approval.setApprovalStatus(ApprovalStatus.PENDING);

        approval = approvalRepository.save(approval);

        return approvalRepository.findDetailedById(approval.getId())
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Unable to load the submitted approval request"));
    }

    /**
     * Admin recommendation only; this is NOT the final decision.
     */
    @Transactional
    public RequestApproval decideRequestDirectly(
            Long requestId,
            String loggedInEmail,
            ApprovalStatus recommendation,
            String comments) {

        User admin = findUser(loggedInEmail);

        if (admin.getRole() != UserRole.ADMIN) {
            throw new SecurityException(
                    "Only Admins can make recommendations");
        }

        validateDecision(recommendation);

        List<RequestApproval> approvals = approvalRepository
                .findByQuotationRequest_IdOrderByRequestedAtDesc(requestId);

        RequestApproval approval = approvals.stream()
                .filter(a -> a.getApprovalStatus() == ApprovalStatus.PENDING)
                .findFirst()
                .orElseThrow(() ->
                        new IllegalStateException(
                                "No pending approval request exists for this quotation"));

        return saveAdminRecommendation(
                approval, admin, recommendation, comments);
    }

    /**
     * Assigned Admin recommends APPROVED or REJECTED.
     */
    @Transactional
    public RequestApproval decideApproval(
            Long approvalId,
            String loggedInEmail,
            ApprovalStatus recommendation,
            String comments) {

        User admin = findUser(loggedInEmail);

        if (admin.getRole() != UserRole.ADMIN) {
            throw new SecurityException(
                    "Only Admins can make recommendations");
        }

        validateDecision(recommendation);

        RequestApproval approval = approvalRepository
                .findDetailedById(approvalId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Approval request not found"));

        return saveAdminRecommendation(
                approval, admin, recommendation, comments);
    }

    /**
     * Admin makes an immediate final decision without sending the request
     * to the Viewer for final review.
     */
    @Transactional
    public RequestApproval directDecideApproval(
            Long approvalId,
            String loggedInEmail,
            ApprovalStatus decision,
            String comments) {

        User admin = findUser(loggedInEmail);

        if (admin.getRole() != UserRole.ADMIN) {
            throw new SecurityException(
                    "Only Admins can make direct final decisions");
        }

        validateDecision(decision);

        RequestApproval approval = approvalRepository
                .findDetailedById(approvalId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Approval request not found"));

        if (approval.getApprovalStatus() != ApprovalStatus.PENDING) {
            throw new IllegalStateException(
                    "This approval request has already been decided");
        }

        boolean isMainAdmin = admin.getCreatedBy() == null;

        if (!isMainAdmin
                && (approval.getAssignedAdmin() == null
                || !approval.getAssignedAdmin().getId().equals(admin.getId()))) {

            throw new SecurityException(
                    "This approval request is not assigned to you");
        }

        if (approval.getAdminRecommendation() != null) {
            throw new IllegalStateException(
                    "An Admin recommendation has already been submitted. "
                    + "This request must follow the Viewer final-review process.");
        }

        validateClientAcceptedLatestQuotation(
                approval.getQuotationRequest().getId());

        approval.setApprovalStatus(decision);
        approval.setDecidedBy(admin);
        approval.setDecidedAt(LocalDateTime.now());
        approval.setComments(comments);

        approvalRepository.save(approval);

        log.info(
                "ADMIN DIRECT DECISION | Approval ID: {} | Decision: {} | Admin: {}",
                approvalId,
                decision,
                admin.getEmail());

        return approvalRepository.findDetailedById(approval.getId())
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Unable to load the updated approval request"));
    }

    /**
     * Assigned Viewer makes the final decision after Admin recommendation.
     */
    @Transactional
    public RequestApproval finalizeApproval(
            Long approvalId,
            String loggedInEmail,
            ApprovalStatus decision,
            String comments) {

        User viewer = findUser(loggedInEmail);

        if (viewer.getRole() != UserRole.VIEWER) {
            throw new SecurityException(
                    "Only Viewers can make the final approval decision");
        }

        validateDecision(decision);

        RequestApproval approval = approvalRepository
                .findDetailedById(approvalId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Approval request not found"));

        if (approval.getApprovalStatus() != ApprovalStatus.PENDING) {
            throw new IllegalStateException(
                    "This approval request has already been decided");
        }

        if (approval.getAssignedViewer() == null
                || !approval.getAssignedViewer().getId().equals(viewer.getId())) {

            throw new SecurityException(
                    "This final-review request is not assigned to you");
        }

        if (approval.getAdminRecommendation() == null) {
            throw new IllegalStateException(
                    "The assigned Admin must make a recommendation first");
        }

        validateClientAcceptedLatestQuotation(
                approval.getQuotationRequest().getId());

        approval.setApprovalStatus(decision);
        approval.setDecidedBy(viewer);
        approval.setDecidedAt(LocalDateTime.now());
        approval.setComments(comments);

        approvalRepository.save(approval);

        return approvalRepository.findDetailedById(approval.getId())
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Unable to load the updated approval request"));
    }

    /**
     * Returns only Admin requests waiting for an Admin recommendation.
     */
    @Transactional(readOnly = true)
    public List<RequestApproval> getPendingApprovalsForAdmin(
            String loggedInEmail) {

        User admin = findUser(loggedInEmail);

        if (admin.getRole() != UserRole.ADMIN) {
            throw new SecurityException(
                    "Only Admins can view pending approvals");
        }

        return approvalRepository
                .findByAssignedAdmin_IdAndApprovalStatusAndAdminRecommendationIsNullOrderByRequestedAtDesc(
                        admin.getId(),
                        ApprovalStatus.PENDING);
    }

    /**
     * Returns final-review requests assigned to the logged-in Viewer.
     */
    @Transactional
    public List<RequestApproval> getApprovalsForViewer(
            String loggedInEmail) {

        User viewer = findUser(loggedInEmail);

        if (viewer.getRole() != UserRole.VIEWER) {
            throw new SecurityException(
                    "Only Viewers can view final-review approvals");
        }

        assignUnassignedFinalReviewTasks();

        return approvalRepository
                .findByAssignedViewer_IdAndApprovalStatusAndAdminRecommendationIsNotNullOrderByAdminRecommendedAtDesc(
                        viewer.getId(),
                        ApprovalStatus.PENDING);
    }

    /**
     * Saves the Admin recommendation and assigns the final-review task
     * to the active Viewer with the fewest pending final-review tasks.
     */
    private RequestApproval saveAdminRecommendation(
            RequestApproval approval,
            User admin,
            ApprovalStatus recommendation,
            String comments) {

        if (approval.getApprovalStatus() != ApprovalStatus.PENDING) {
            throw new IllegalStateException(
                    "This approval request has already been decided");
        }

        if (approval.getAssignedAdmin() == null
                || !approval.getAssignedAdmin().getId().equals(admin.getId())) {

            throw new SecurityException(
                    "This approval request is not assigned to you");
        }

        if (approval.getAdminRecommendation() != null) {
            throw new IllegalStateException(
                    "The Admin recommendation has already been submitted");
        }

        validateClientAcceptedLatestQuotation(
                approval.getQuotationRequest().getId());

        assignUnassignedFinalReviewTasks();

        User finalViewer = getLeastLoadedViewer();

        approval.setAssignedViewer(finalViewer);
        approval.setAdminRecommendation(recommendation);
        approval.setAdminRecommendationComments(comments);
        approval.setAdminRecommendedAt(LocalDateTime.now());

        // Keep approvalStatus PENDING until the final Viewer decides.
        approvalRepository.save(approval);

        return approvalRepository.findDetailedById(approval.getId())
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Unable to load the updated approval recommendation"));
    }

    /**
     * Selects the active Admin subaccount with the fewest requests
     * still waiting for an Admin recommendation.
     */
    private User getLeastLoadedAdmin() {

        User mainAdmin = userRepository
                .findByRoleAndIsActiveTrue(UserRole.ADMIN)
                .stream()
                .filter(admin -> admin.getCreatedBy() == null)
                .min(Comparator.comparing(User::getId))
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Active Main Admin account was not found"));

        List<User> activeAdminSubaccounts = userRepository
                .findByCreatedBy_IdAndRoleAndIsActiveTrue(
                        mainAdmin.getId(),
                        UserRole.ADMIN);

        if (activeAdminSubaccounts.isEmpty()) {
            throw new IllegalStateException(
                    "No active Admin subaccounts are available");
        }

        User selectedAdmin = activeAdminSubaccounts.stream()
                .min(Comparator
                        .comparingLong(
                                (User admin) ->
                                        approvalRepository
                                                .countByAssignedAdmin_IdAndApprovalStatusAndAdminRecommendationIsNull(
                                                        admin.getId(),
                                                        ApprovalStatus.PENDING))
                        .thenComparing(User::getId))
                .orElseThrow();

        log.info(
                "ADMIN SELECTED | Admin ID: {} | Name: {} | Pending recommendations: {}",
                selectedAdmin.getId(),
                selectedAdmin.getName(),
                approvalRepository
                        .countByAssignedAdmin_IdAndApprovalStatusAndAdminRecommendationIsNull(
                                selectedAdmin.getId(),
                                ApprovalStatus.PENDING));

        return selectedAdmin;
    }

    /**
     * Selects the active Viewer subaccount with the fewest pending
     * final-review tasks.
     */
    private User getLeastLoadedViewer() {

        User mainViewer = userRepository
                .findByRoleAndIsActiveTrue(UserRole.VIEWER)
                .stream()
                .filter(viewer -> viewer.getCreatedBy() == null)
                .min(Comparator.comparing(User::getId))
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Active Main Viewer account was not found"));

        List<User> activeViewerSubaccounts = userRepository
                .findByCreatedBy_IdAndRoleAndIsActiveTrue(
                        mainViewer.getId(),
                        UserRole.VIEWER);

        if (activeViewerSubaccounts.isEmpty()) {
            throw new IllegalStateException(
                    "No active Viewer subaccounts are available");
        }

        User selectedViewer = activeViewerSubaccounts.stream()
                .min(Comparator
                        .comparingLong(
                                (User viewer) ->
                                        approvalRepository
                                                .countByAssignedViewer_IdAndApprovalStatusAndAdminRecommendationIsNotNull(
                                                        viewer.getId(),
                                                        ApprovalStatus.PENDING))
                        .thenComparing(User::getId))
                .orElseThrow();

        log.info(
                "FINAL VIEWER SELECTED | Viewer ID: {} | Name: {} | Pending final reviews: {}",
                selectedViewer.getId(),
                selectedViewer.getName(),
                approvalRepository
                        .countByAssignedViewer_IdAndApprovalStatusAndAdminRecommendationIsNotNull(
                                selectedViewer.getId(),
                                ApprovalStatus.PENDING));

        return selectedViewer;
    }

    /**
     * Assigns any older pending final-review tasks that do not yet
     * have an assigned Viewer.
     */
    private void assignUnassignedFinalReviewTasks() {

        List<RequestApproval> unassignedTasks =
                approvalRepository
                        .findByAssignedViewerIsNullAndApprovalStatusAndAdminRecommendationIsNotNullOrderByAdminRecommendedAtAsc(
                                ApprovalStatus.PENDING);

        for (RequestApproval task : unassignedTasks) {

            task.setAssignedViewer(getLeastLoadedViewer());

            approvalRepository.save(task);
        }
    }

    /**
     * Ensures that the client accepted the latest quotation version.
     */
    private void validateClientAcceptedLatestQuotation(Long requestId) {

        Quotation latestQuotation = quotationRepository
                .findFirstByQuotationRequestIdOrderByVersionNoDesc(requestId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Cannot process this request because no quotation "
                                + "has been generated yet."));

        String responseStatus = latestQuotation.getResponseStatus();

        if (responseStatus == null
                || !"ACCEPTED".equalsIgnoreCase(responseStatus.trim())) {

            throw new IllegalStateException(
                    "Cannot approve or reject this request internally. "
                    + "The client must first accept the latest quotation ("
                    + latestQuotation.getQuotationNumber()
                    + ") using the Accept link in the quotation email.");
        }
    }

    private void validateDecision(ApprovalStatus decision) {

        if (decision != ApprovalStatus.APPROVED
                && decision != ApprovalStatus.REJECTED) {

            throw new IllegalArgumentException(
                    "Decision must be APPROVED or REJECTED");
        }
    }

    private User findUser(String email) {

        return userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Logged-in user not found"));
    }
}
