
package com.insurance.quotation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.insurance.quotation.entity.RequestApproval;
import com.insurance.quotation.entity.enums.ApprovalStatus;

public interface RequestApprovalRepository
        extends JpaRepository<RequestApproval, Long> {

    // Check whether an approval with the specified status exists
    boolean existsByQuotationRequest_IdAndApprovalStatus(
            Long requestId,
            ApprovalStatus approvalStatus);

    // Get approval history for a quotation request
    List<RequestApproval> findByQuotationRequest_IdOrderByRequestedAtDesc(
            Long requestId);

    // Get approval requests by status, ordered by request creation time
    List<RequestApproval> findByApprovalStatusOrderByRequestedAtDesc(
            ApprovalStatus approvalStatus);

    // Get the latest approval record by request creation time
    Optional<RequestApproval>
            findFirstByQuotationRequest_IdOrderByRequestedAtDesc(
                    Long requestId);

    // Get the latest actual internal decision.
    // Pending records without a decision are excluded.
    Optional<RequestApproval>
            findFirstByQuotationRequest_IdAndDecidedAtIsNotNullOrderByDecidedAtDesc(
                    Long requestId);

    // Get approval decisions by status, ordered by decision time
    List<RequestApproval>
            findByApprovalStatusOrderByDecidedAtDesc(
                    ApprovalStatus approvalStatus);

    // Count approval requests submitted by this user
    long countByRequestedBy_Id(Long userId);

    // Count approval decisions made by this user
    long countByDecidedBy_Id(Long userId);
}
