
package com.insurance.quotation.repository;

import com.insurance.quotation.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    @Query(
        value = "SELECT COUNT(*) FROM audit_logs WHERE user_id = :userId",
        nativeQuery = true
    )
    long countByUserId(@Param("userId") Long userId);
}
