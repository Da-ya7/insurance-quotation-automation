
package com.insurance.quotation.service.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.insurance.quotation.entity.ChatbotPdfAccess;
import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.repository.ChatbotPdfAccessRepository;

@Service
public class ChatbotPdfAccessService {

    private static final int TOKEN_BYTES = 32;

    private static final int TOKEN_EXPIRY_MINUTES = 15;

    private final SecureRandom secureRandom = new SecureRandom();

    private final ChatbotPdfAccessRepository accessRepository;

    public ChatbotPdfAccessService(
            ChatbotPdfAccessRepository accessRepository) {

        this.accessRepository = accessRepository;
    }

    /**
     * Generates a secure PDF access token.
     * Only the SHA-256 hash is stored in the database.
     */
    @Transactional
    public IssuedPdfAccess issueAccess(Quotation quotation) {

        if (quotation == null || quotation.getId() == null) {
            throw new IllegalArgumentException(
                    "A saved quotation is required");
        }

        if (quotation.getPdfPath() == null
                || quotation.getPdfPath().isBlank()) {
            throw new IllegalStateException(
                    "Quotation PDF is not available");
        }

        byte[] randomBytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(randomBytes);

        String rawToken = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(randomBytes);

        String tokenHash = hashToken(rawToken);

        LocalDateTime expiresAt =
                LocalDateTime.now().plusMinutes(TOKEN_EXPIRY_MINUTES);

        ChatbotPdfAccess access = new ChatbotPdfAccess();
        access.setQuotation(quotation);
        access.setTokenHash(tokenHash);
        access.setExpiresAt(expiresAt);

        accessRepository.save(access);

        return new IssuedPdfAccess(rawToken, expiresAt);
    }

    /**
     * Validates the supplied token for the exact quotation.
     * Expired and revoked tokens are rejected.
     */
    @Transactional(readOnly = true)
    public Long validateAccess(String rawToken, Long quotationId) {

        if (rawToken == null || rawToken.isBlank()
                || quotationId == null) {
            throw new SecurityException(
                    "Invalid PDF access token");
        }

        String tokenHash = hashToken(rawToken);

        ChatbotPdfAccess access = accessRepository
                .findByTokenHash(tokenHash)
                .orElseThrow(() ->
                        new SecurityException(
                                "Invalid PDF access token"));

        if (access.getQuotation() == null
                || !quotationId.equals(access.getQuotation().getId())) {
            throw new SecurityException(
                    "PDF access is not authorized");
        }

        if (access.getRevokedAt() != null) {
            throw new SecurityException(
                    "PDF access has been revoked");
        }

        if (access.getExpiresAt() == null
                || !access.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new SecurityException(
                    "PDF access token has expired");
        }

        return access.getQuotation().getId();
    }

    /**
     * Revokes an existing PDF access token.
     */
    @Transactional
    public void revokeAccess(String rawToken) {

        if (rawToken == null || rawToken.isBlank()) {
            return;
        }

        String tokenHash = hashToken(rawToken);

        accessRepository.findByTokenHash(tokenHash)
                .ifPresent(access -> {

                    if (access.getRevokedAt() == null) {
                        access.setRevokedAt(LocalDateTime.now());
                        accessRepository.save(access);
                    }
                });
    }

    /**
     * Creates a SHA-256 hexadecimal hash of the token.
     */
    private String hashToken(String rawToken) {

        try {
            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    rawToken.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 algorithm is unavailable",
                    exception);
        }
    }

    public record IssuedPdfAccess(
            String token,
            LocalDateTime expiresAt) {
    }
}
