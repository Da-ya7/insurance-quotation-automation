
package com.insurance.quotation.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.enums.RequestStatus;
import com.insurance.quotation.entity.enums.UserRole;

public interface QuotationRequestRepository
        extends JpaRepository<QuotationRequest, Long> {

    List<QuotationRequest> findByStatus(RequestStatus status);

    List<QuotationRequest> findByStatusIn(Collection<RequestStatus> statuses);

    List<QuotationRequest> findAllByOrderByCreatedAtDesc();

    // Retrieve all requests belonging to a particular client.
    List<QuotationRequest> findByClient_IdOrderByCreatedAtDesc(Long clientId);

    // Retrieve pending requests for the sender's email address.
    List<QuotationRequest> findByClient_EmailIgnoreCaseAndStatusInOrderByCreatedAtDesc(
            String email,
            Collection<RequestStatus> statuses
    );

    long countByClientId(Long clientId);

    long countByStatusIn(Collection<RequestStatus> statuses);

    Optional<QuotationRequest> findFirstByClientIdAndStatusInOrderByIdDesc(
            Long clientId,
            Collection<RequestStatus> statuses
    );

    /**
     * Rows of [date, count] for the dashboard graph.
     */
    @Query(
        value = "SELECT DATE(created_at) AS d, COUNT(*) AS c "
              + "FROM quotation_requests "
              + "WHERE created_at >= :since "
              + "GROUP BY DATE(created_at)",
        nativeQuery = true
    )
    List<Object[]> countCreatedPerDay(
            @Param("since") LocalDateTime since
    );

    // Existing method: counts all requests assigned to this user.
    long countByAssignedTo_Id(Long userId);

    // Retrieve only requests assigned to a particular Viewer.
    List<QuotationRequest> findByAssignedTo_IdOrderByCreatedAtDesc(
            Long viewerId
    );

    /**
     * Counts requests still waiting for the initial Viewer submission
     * to Admin for a particular Viewer.
     */
    @Query("""
        SELECT COUNT(q)
        FROM QuotationRequest q
        WHERE q.assignedTo.id = :viewerId
          AND NOT EXISTS (
              SELECT ra.id
              FROM RequestApproval ra
              WHERE ra.quotationRequest = q
          )
          AND NOT EXISTS (
              SELECT qt.id
              FROM Quotation qt
              WHERE qt.quotationRequest = q
                AND qt.versionNo = (
                    SELECT MAX(qt2.versionNo)
                    FROM Quotation qt2
                    WHERE qt2.quotationRequest = q
                )
                AND (
                    UPPER(qt.responseStatus) = 'REJECTED'
                    OR qt.closedAt IS NOT NULL
                )
          )
        """)
    long countPendingApprovalClientsForViewer(
            @Param("viewerId") Long viewerId
    );

    /**
     * Counts all requests waiting for First Approval across all Viewers.
     *
     * A request is counted only when:
     * 1. It is assigned to a Viewer.
     * 2. It has no RequestApproval record yet.
     * 3. Its latest quotation response status is ACCEPTED.
     *
     * Requests already submitted to Admin are excluded.
     */
    @Query("""
        SELECT COUNT(DISTINCT q.id)
        FROM QuotationRequest q
        WHERE q.assignedTo.role = :viewerRole
          AND NOT EXISTS (
              SELECT ra.id
              FROM RequestApproval ra
              WHERE ra.quotationRequest = q
          )
          AND EXISTS (
              SELECT qt.id
              FROM Quotation qt
              WHERE qt.quotationRequest = q
                AND qt.versionNo = (
                    SELECT MAX(qt2.versionNo)
                    FROM Quotation qt2
                    WHERE qt2.quotationRequest = q
                )
                AND UPPER(qt.responseStatus) = 'ACCEPTED'
          )
        """)
    long countEligibleInitialViewerSubmissions(
            @Param("viewerRole") UserRole viewerRole
    );
}
