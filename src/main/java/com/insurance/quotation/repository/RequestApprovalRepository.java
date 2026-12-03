
package com.insurance.quotation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.insurance.quotation.entity.RequestApproval;
import com.insurance.quotation.entity.enums.ApprovalStatus;

public interface RequestApprovalRepository
        extends JpaRepository<RequestApproval, Long> {

    // Check whether a pending approval already exists
    boolean existsByQuotationRequest_IdAndApprovalStatus(
            Long requestId,
            ApprovalStatus approvalStatus);

    // Get approval history for a quotation request
    List<RequestApproval> findByQuotationRequest_IdOrderByRequestedAtDesc(
            Long requestId);

    // Get all pending approval requests
    List<RequestApproval> findByApprovalStatusOrderByRequestedAtDesc(
            ApprovalStatus approvalStatus);

    // Get the latest approval record
    Optional<RequestApproval>
            findFirstByQuotationRequest_IdOrderByRequestedAtDesc(
                    Long requestId);

    // Count approval requests submitted by this user
    long countByRequestedBy_Id(Long userId);

    // Count approval decisions made by this user
    long countByDecidedBy_Id(Long userId);
}
