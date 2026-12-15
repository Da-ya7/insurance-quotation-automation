
package com.insurance.quotation.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.insurance.quotation.entity.ChatbotPdfAccess;

public interface ChatbotPdfAccessRepository
        extends JpaRepository<ChatbotPdfAccess, Long> {

    Optional<ChatbotPdfAccess> findByTokenHash(String tokenHash);
}
