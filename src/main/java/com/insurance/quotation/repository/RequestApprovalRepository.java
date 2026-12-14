
package com.insurance.quotation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.insurance.quotation.entity.RequestApproval;
import com.insurance.quotation.entity.enums.ApprovalStatus;

public interface RequestApprovalRepository
        extends JpaRepository<RequestApproval, Long> {

    /**
     * Loads all approval workflows with the decision-maker details.
     * Used by the global Quotation Requests workflow display.
     */
    @Override
    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval> findAll();

    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    Optional<RequestApproval> findDetailedById(Long id);

    boolean existsByQuotationRequest_IdAndApprovalStatus(
            Long requestId,
            ApprovalStatus approvalStatus);

    // Check whether this quotation request has EVER entered approval.
    // Prevents resubmission after a final APPROVED or REJECTED decision.
    boolean existsByQuotationRequest_Id(Long requestId);

    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval> findByQuotationRequest_IdOrderByRequestedAtDesc(
            Long requestId);

    List<RequestApproval> findByApprovalStatusOrderByRequestedAtDesc(
            ApprovalStatus approvalStatus);

    Optional<RequestApproval>
            findFirstByQuotationRequest_IdOrderByRequestedAtDesc(
                    Long requestId);

    Optional<RequestApproval>
            findFirstByQuotationRequest_IdAndDecidedAtIsNotNullOrderByDecidedAtDesc(
                    Long requestId);

    List<RequestApproval>
            findByApprovalStatusOrderByDecidedAtDesc(
                    ApprovalStatus approvalStatus);

    long countByRequestedBy_Id(Long userId);

    long countByDecidedBy_Id(Long userId);

    // Existing Admin approval list.
    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval>
            findByAssignedAdmin_IdAndApprovalStatusOrderByRequestedAtDesc(
                    Long adminId,
                    ApprovalStatus approvalStatus);

    // Admin tasks waiting for recommendation only.
    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval>
            findByAssignedAdmin_IdAndApprovalStatusAndAdminRecommendationIsNullOrderByRequestedAtDesc(
                    Long adminId,
                    ApprovalStatus approvalStatus);

    // Counts ALL approval requests assigned to this Admin.
    long countByAssignedAdmin_Id(Long adminId);

    // Existing pending-count functionality.
    long countByAssignedAdmin_IdAndApprovalStatus(
            Long adminId,
            ApprovalStatus approvalStatus);

    // Counts only requests still waiting for an Admin recommendation.
    long countByAssignedAdmin_IdAndApprovalStatusAndAdminRecommendationIsNull(
            Long adminId,
            ApprovalStatus approvalStatus);

    // Original Viewer submission history.
    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval>
            findByRequestedBy_IdOrderByRequestedAtDesc(Long viewerId);

    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval>
            findByRequestedBy_IdAndApprovalStatusOrderByRequestedAtDesc(
                    Long viewerId,
                    ApprovalStatus approvalStatus);

    long countByRequestedBy_IdAndApprovalStatus(
            Long viewerId,
            ApprovalStatus approvalStatus);

    // Counts pending final-review tasks assigned to a Viewer.
    long countByAssignedViewer_IdAndApprovalStatusAndAdminRecommendationIsNotNull(
            Long viewerId,
            ApprovalStatus approvalStatus);

    // Finds older pending final-review tasks that have no assigned Viewer.
    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval>
            findByAssignedViewerIsNullAndApprovalStatusAndAdminRecommendationIsNotNullOrderByAdminRecommendedAtAsc(
                    ApprovalStatus approvalStatus);

    // Returns final-review tasks assigned to the logged-in Viewer.
    @EntityGraph(attributePaths = {
            "quotationRequest",
            "quotationRequest.client",
            "requestedBy",
            "assignedAdmin",
            "assignedViewer",
            "decidedBy"
    })
    List<RequestApproval>
            findByAssignedViewer_IdAndApprovalStatusAndAdminRecommendationIsNotNullOrderByAdminRecommendedAtDesc(
                    Long viewerId,
                    ApprovalStatus approvalStatus);

    /**
     * Counts distinct quotation requests that have entered the internal
     * approval workflow and are still pending.
     *
     * Includes:
     * 1. Requests waiting for Admin Recommendation.
     * 2. Requests waiting for Final Viewer Approval.
     *
     * Excludes requests whose final approval status is APPROVED or REJECTED.
     */
    @Query("""
        SELECT COUNT(DISTINCT ra.quotationRequest.id)
        FROM RequestApproval ra
        WHERE ra.approvalStatus = :approvalStatus
        """)
    long countDistinctPendingQuotationRequests(
            @Param("approvalStatus") ApprovalStatus approvalStatus
    );
}
