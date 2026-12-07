
// package com.insurance.quotation.service.approval;

// import java.time.LocalDateTime;
// import java.util.List;
// import java.util.Optional;

// import org.slf4j.Logger;
// import org.slf4j.LoggerFactory;
// import org.springframework.stereotype.Service;
// import org.springframework.transaction.annotation.Transactional;

// import com.insurance.quotation.entity.Quotation;
// import com.insurance.quotation.entity.RequestApproval;
// import com.insurance.quotation.entity.QuotationRequest;
// import com.insurance.quotation.entity.User;
// import com.insurance.quotation.entity.enums.ApprovalStatus;
// import com.insurance.quotation.entity.enums.UserRole;
// import com.insurance.quotation.mailbox.OutboundMailer;
// import com.insurance.quotation.repository.QuotationRepository;
// import com.insurance.quotation.repository.QuotationRequestRepository;
// import com.insurance.quotation.repository.RequestApprovalRepository;
// import com.insurance.quotation.repository.UserRepository;

// @Service
// public class RequestApprovalService {

//     private static final Logger log =
//             LoggerFactory.getLogger(RequestApprovalService.class);

//     private final RequestApprovalRepository approvalRepository;
//     private final QuotationRequestRepository requestRepository;
//     private final QuotationRepository quotationRepository;
//     private final UserRepository userRepository;
//     private final OutboundMailer outboundMailer;

//     public RequestApprovalService(
//             RequestApprovalRepository approvalRepository,
//             QuotationRequestRepository requestRepository,
//             QuotationRepository quotationRepository,
//             UserRepository userRepository,
//             OutboundMailer outboundMailer) {

//         this.approvalRepository = approvalRepository;
//         this.requestRepository = requestRepository;
//         this.quotationRepository = quotationRepository;
//         this.userRepository = userRepository;
//         this.outboundMailer = outboundMailer;
//     }

//     @Transactional
//     public RequestApproval submitForApproval(
//             Long requestId, String loggedInEmail) {

//         User user = findUser(loggedInEmail);

//         QuotationRequest request = requestRepository.findById(requestId)
//                 .orElseThrow(() ->
//                         new IllegalArgumentException(
//                                 "Quotation request not found"));

//         if (user.getRole() == UserRole.VIEWER) {

//             boolean alreadyPending = approvalRepository
//                     .existsByQuotationRequest_IdAndApprovalStatus(
//                             requestId, ApprovalStatus.PENDING);

//             if (alreadyPending) {
//                 throw new IllegalStateException(
//                         "An approval request is already pending");
//             }

//             RequestApproval approval = new RequestApproval();
//             approval.setQuotationRequest(request);
//             approval.setRequestedBy(user);
//             approval.setApprovalStatus(ApprovalStatus.PENDING);

//             return approvalRepository.save(approval);
//         }

//         if (isAuthorizedDecisionMaker(user)) {

//             return decideRequestDirectly(
//                     requestId,
//                     loggedInEmail,
//                     ApprovalStatus.APPROVED,
//                     "Approved directly by " + user.getRole());
//         }

//         throw new SecurityException(
//                 "Only Viewers, Admins and Approvers can submit or approve requests");
//     }

//     @Transactional
//     public RequestApproval decideRequestDirectly(
//             Long requestId,
//             String loggedInEmail,
//             ApprovalStatus decision,
//             String comments) {

//         User decisionMaker = findUser(loggedInEmail);

//         if (!isAuthorizedDecisionMaker(decisionMaker)) {
//             throw new SecurityException(
//                     "Only Admins and Approvers can decide quotation requests");
//         }

//         validateDecision(decision);

//         QuotationRequest request = requestRepository.findById(requestId)
//                 .orElseThrow(() ->
//                         new IllegalArgumentException(
//                                 "Quotation request not found"));

//         // Client acceptance is mandatory before internal approval.
//         if (decision == ApprovalStatus.APPROVED) {
//             validateClientAcceptedLatestQuotation(requestId);
//         }

//         List<RequestApproval> previousApprovals = approvalRepository
//                 .findByQuotationRequest_IdOrderByRequestedAtDesc(requestId);

//         Optional<RequestApproval> pendingApproval = previousApprovals.stream()
//                 .filter(a ->
//                         a.getApprovalStatus() == ApprovalStatus.PENDING)
//                 .findFirst();

//         RequestApproval approval;

//         if (pendingApproval.isPresent()) {
//             approval = pendingApproval.get();
//         } else {
//             approval = new RequestApproval();
//             approval.setQuotationRequest(request);
//             approval.setRequestedBy(decisionMaker);
//         }

//         approval.setApprovalStatus(decision);
//         approval.setDecidedBy(decisionMaker);
//         approval.setDecidedAt(LocalDateTime.now());

//         approval.setComments(
//                 comments != null && !comments.isBlank()
//                         ? comments
//                         : decision == ApprovalStatus.APPROVED
//                                 ? "Approved directly by "
//                                         + decisionMaker.getRole()
//                                 : "Rejected directly by "
//                                         + decisionMaker.getRole());

//         return approvalRepository.save(approval);
//     }

//     @Transactional
//     public RequestApproval decideApproval(
//             Long approvalId,
//             String loggedInEmail,
//             ApprovalStatus decision,
//             String comments) {

//         User decisionMaker = findUser(loggedInEmail);

//         if (!isAuthorizedDecisionMaker(decisionMaker)) {
//             throw new SecurityException(
//                     "Only Admins and Approvers can decide approval requests");
//         }

//         validateDecision(decision);

//         RequestApproval approval = approvalRepository.findById(approvalId)
//                 .orElseThrow(() ->
//                         new IllegalArgumentException(
//                                 "Approval request not found"));

//         if (approval.getApprovalStatus() != ApprovalStatus.PENDING) {
//             throw new IllegalStateException(
//                     "This approval request has already been decided");
//         }

//         // Client acceptance is mandatory before internal approval.
//         if (decision == ApprovalStatus.APPROVED) {

//             Long requestId = approval.getQuotationRequest().getId();

//             validateClientAcceptedLatestQuotation(requestId);
//         }

//         approval.setApprovalStatus(decision);
//         approval.setDecidedBy(decisionMaker);
//         approval.setDecidedAt(LocalDateTime.now());
//         approval.setComments(comments);

//         return approvalRepository.save(approval);
//     }

//     /**
//      * Ensures that the client has accepted the latest quotation version
//      * before an Admin or Approver can approve the quotation request.
//      */
//     private void validateClientAcceptedLatestQuotation(Long requestId) {

//         Quotation latestQuotation = quotationRepository
//                 .findFirstByQuotationRequestIdOrderByVersionNoDesc(requestId)
//                 .orElseThrow(() ->
//                         new IllegalStateException(
//                                 "Cannot approve this request because no quotation "
//                                 + "has been generated yet."));

//         String responseStatus = latestQuotation.getResponseStatus();

//         if (responseStatus == null
//                 || !"ACCEPTED".equalsIgnoreCase(responseStatus.trim())) {

//             throw new IllegalStateException(
//                     "Cannot approve this request. The client must first "
//                     + "accept the latest quotation ("
//                     + latestQuotation.getQuotationNumber()
//                     + ") using the Accept link in the quotation email.");
//         }
//     }

//     private boolean isAuthorizedDecisionMaker(User user) {
//         return user.getRole() == UserRole.ADMIN
//                 || user.getRole() == UserRole.APPROVER;
//     }

//     private void validateDecision(ApprovalStatus decision) {

//         if (decision != ApprovalStatus.APPROVED
//                 && decision != ApprovalStatus.REJECTED) {

//             throw new IllegalArgumentException(
//                     "Decision must be APPROVED or REJECTED");
//         }
//     }

//     private User findUser(String email) {

//         return userRepository.findByEmail(email)
//                 .orElseThrow(() ->
//                         new IllegalArgumentException(
//                                 "Logged-in user not found"));
//     }

//     private void notifyApprovers(
//             Long requestId,
//             User requester,
//             QuotationRequest request) {

//         List<User> approvers = userRepository.findByRole(UserRole.APPROVER);

//         if (approvers.isEmpty()) {
//             log.warn(
//                     "No users with APPROVER role found for request {}",
//                     requestId);
//             return;
//         }

//         String subject =
//                 "IQAS - Approval Required for Request #" + requestId;

//         String body = "Hello,\n\n"
//                 + "A new internal approval request requires your attention.\n\n"
//                 + "Request ID: " + requestId + "\n"
//                 + "Requested by: " + requester.getName() + "\n"
//                 + "Client: " + request.getClient().getName() + "\n\n"
//                 + "Please log in to IQAS to review and approve or reject "
//                 + "this request.\n";

//         for (User approver : approvers) {
//             try {
//                 outboundMailer.sendPlain(
//                         approver.getEmail(), subject, body);
//             } catch (RuntimeException exception) {
//                 log.error(
//                         "Failed to notify approver {} about request {}",
//                         approver.getEmail(),
//                         requestId,
//                         exception);
//             }
//         }
//     }
// }





package com.insurance.quotation.service.approval;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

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
import com.insurance.quotation.mailbox.OutboundMailer;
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
    private final OutboundMailer outboundMailer;

    public RequestApprovalService(
            RequestApprovalRepository approvalRepository,
            QuotationRequestRepository requestRepository,
            QuotationRepository quotationRepository,
            UserRepository userRepository,
            OutboundMailer outboundMailer) {

        this.approvalRepository = approvalRepository;
        this.requestRepository = requestRepository;
        this.quotationRepository = quotationRepository;
        this.userRepository = userRepository;
        this.outboundMailer = outboundMailer;
    }

    /**
     * Viewer submits a request for approval.
     * Admin and Approver can approve directly.
     */
    @Transactional
    public RequestApproval submitForApproval(
            Long requestId,
            String loggedInEmail) {

        User user = findUser(loggedInEmail);

        QuotationRequest request = requestRepository.findById(requestId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Quotation request not found"));

        // Both Viewer submission and internal decisions require
        // the client to have accepted the latest quotation.
        validateClientAcceptedLatestQuotation(requestId);

        if (user.getRole() == UserRole.VIEWER) {

            boolean alreadyPending = approvalRepository
                    .existsByQuotationRequest_IdAndApprovalStatus(
                            requestId,
                            ApprovalStatus.PENDING);

            if (alreadyPending) {
                throw new IllegalStateException(
                        "An approval request is already pending");
            }

            RequestApproval approval = new RequestApproval();
            approval.setQuotationRequest(request);
            approval.setRequestedBy(user);
            approval.setApprovalStatus(ApprovalStatus.PENDING);

            RequestApproval savedApproval =
                    approvalRepository.save(approval);

            // Notify authorized Approvers.
            notifyApprovers(requestId, user, request);

            return savedApproval;
        }

        if (isAuthorizedDecisionMaker(user)) {

            return decideRequestDirectly(
                    requestId,
                    loggedInEmail,
                    ApprovalStatus.APPROVED,
                    "Approved directly by " + user.getRole());
        }

        throw new SecurityException(
                "Only Viewers, Admins and Approvers can submit or approve requests");
    }

    /**
     * Admin or Approver makes a direct decision.
     */
    @Transactional
    public RequestApproval decideRequestDirectly(
            Long requestId,
            String loggedInEmail,
            ApprovalStatus decision,
            String comments) {

        User decisionMaker = findUser(loggedInEmail);

        if (!isAuthorizedDecisionMaker(decisionMaker)) {
            throw new SecurityException(
                    "Only Admins and Approvers can decide quotation requests");
        }

        validateDecision(decision);

        QuotationRequest request = requestRepository.findById(requestId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Quotation request not found"));

        // Neither internal approval nor rejection is permitted
        // unless the client accepted the latest quotation.
        validateClientAcceptedLatestQuotation(requestId);

        List<RequestApproval> previousApprovals = approvalRepository
                .findByQuotationRequest_IdOrderByRequestedAtDesc(requestId);

        Optional<RequestApproval> pendingApproval = previousApprovals.stream()
                .filter(a ->
                        a.getApprovalStatus() == ApprovalStatus.PENDING)
                .findFirst();

        RequestApproval approval;

        if (pendingApproval.isPresent()) {
            approval = pendingApproval.get();
        } else {
            approval = new RequestApproval();
            approval.setQuotationRequest(request);
            approval.setRequestedBy(decisionMaker);
        }

        approval.setApprovalStatus(decision);
        approval.setDecidedBy(decisionMaker);
        approval.setDecidedAt(LocalDateTime.now());

        approval.setComments(
                comments != null && !comments.isBlank()
                        ? comments
                        : decision == ApprovalStatus.APPROVED
                                ? "Approved directly by "
                                        + decisionMaker.getRole()
                                : "Rejected directly by "
                                        + decisionMaker.getRole());

        return approvalRepository.save(approval);
    }

    /**
     * Approver decides a pending Viewer-submitted approval request.
     */
    @Transactional
    public RequestApproval decideApproval(
            Long approvalId,
            String loggedInEmail,
            ApprovalStatus decision,
            String comments) {

        User decisionMaker = findUser(loggedInEmail);

        if (!isAuthorizedDecisionMaker(decisionMaker)) {
            throw new SecurityException(
                    "Only Admins and Approvers can decide approval requests");
        }

        validateDecision(decision);

        RequestApproval approval = approvalRepository.findById(approvalId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Approval request not found"));

        if (approval.getApprovalStatus() != ApprovalStatus.PENDING) {
            throw new IllegalStateException(
                    "This approval request has already been decided");
        }

        Long requestId = approval.getQuotationRequest().getId();

        // Recheck the latest quotation at decision time.
        // Both APPROVED and REJECTED require client acceptance.
        validateClientAcceptedLatestQuotation(requestId);

        approval.setApprovalStatus(decision);
        approval.setDecidedBy(decisionMaker);
        approval.setDecidedAt(LocalDateTime.now());
        approval.setComments(comments);

        return approvalRepository.save(approval);
    }

    /**
     * Ensures that the client accepted the latest quotation version.
     *
     * Internal approval and rejection must not be performed when
     * the client rejected, has not responded, or the quotation
     * has not been sent.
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

    /**
     * Only Admin and Approver can make internal decisions.
     */
    private boolean isAuthorizedDecisionMaker(User user) {

        return user.getRole() == UserRole.ADMIN
                || user.getRole() == UserRole.APPROVER;
    }

    /**
     * Only APPROVED and REJECTED are valid decisions.
     */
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

    /**
     * Sends an email notification to all users with APPROVER role
     * when a Viewer submits an approval request.
     */
    private void notifyApprovers(
            Long requestId,
            User requester,
            QuotationRequest request) {

        List<User> approvers = userRepository.findByRole(UserRole.APPROVER);

        if (approvers.isEmpty()) {
            log.warn(
                    "No users with APPROVER role found for request {}",
                    requestId);
            return;
        }

        String subject =
                "IQAS - Approval Required for Request #" + requestId;

        String body = "Hello,\n\n"
                + "A new internal approval request requires your attention.\n\n"
                + "Request ID: " + requestId + "\n"
                + "Requested by: " + requester.getName() + "\n"
                + "Client: " + request.getClient().getName() + "\n\n"
                + "The client has accepted the latest quotation.\n\n"
                + "Please log in to IQAS to review and approve or reject "
                + "this request.\n";

        for (User approver : approvers) {

            try {
                outboundMailer.sendPlain(
                        approver.getEmail(),
                        subject,
                        body);

            } catch (RuntimeException exception) {

                log.error(
                        "Failed to notify approver {} about request {}",
                        approver.getEmail(),
                        requestId,
                        exception);
            }
        }
    }
}
