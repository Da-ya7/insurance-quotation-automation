
package com.insurance.quotation.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.insurance.quotation.entity.Quotation;

public interface QuotationRepository extends JpaRepository<Quotation, Long> {

    List<Quotation> findAllByOrderByCreatedAtDesc();

    Optional<Quotation> findFirstByQuotationRequestIdOrderByVersionNoDesc(
            Long quotationRequestId);

    List<Quotation> findByQuotationRequestIdOrderByVersionNoDesc(
            Long quotationRequestId);

    long countByStatus(String status);

    @Query(value = "SELECT DATE(created_at) AS d, COUNT(*) AS c FROM quotations "
            + "WHERE version_no = 1 AND created_at >= :since GROUP BY DATE(created_at)",
            nativeQuery = true)
    List<Object[]> countCreatedPerDay(@Param("since") LocalDateTime since);

    Optional<Quotation> findByResponseToken(String responseToken);

    List<Quotation> findByResponseStatusAndClosedAtIsNull(
            String responseStatus);

    List<Quotation> findByResponseStatusAndClosedAtIsNullAndSentAtIsNotNull(
            String responseStatus);

    // Scheduler query: retrieve eligible quotations.
    @Query("""
            SELECT q
            FROM Quotation q
            WHERE UPPER(q.status) = 'SENT'
              AND UPPER(q.responseStatus) = UPPER(:responseStatus)
              AND q.closedAt IS NULL
              AND q.sentAt IS NOT NULL
              AND q.pdfPath IS NOT NULL
              AND TRIM(q.pdfPath) <> ''
            """)
    List<Quotation> findEligibleForResponseReminder(
            @Param("responseStatus") String responseStatus);

    // Lock quotation when processing a client response.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT q FROM Quotation q WHERE q.responseToken = :responseToken")
    Optional<Quotation> findByResponseTokenForUpdate(
            @Param("responseToken") String responseToken);

    // Lock quotation when the automatic scheduler processes it.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT q
            FROM Quotation q
            WHERE q.id = :id
              AND UPPER(q.responseStatus) = 'PENDING'
              AND q.closedAt IS NULL
            """)
    Optional<Quotation> findPendingQuotationForUpdate(
            @Param("id") Long id);
}
