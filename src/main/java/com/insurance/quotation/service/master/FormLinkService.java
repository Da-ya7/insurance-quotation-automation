
package com.insurance.quotation.service.master;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FormLinkService {

    public record FormLink(
            long id,
            String token,
            Long clientId,
            Long requestId,
            String insuranceType,
            LocalDateTime expiresAt,
            LocalDateTime usedAt) {

        public boolean isExpired() {
            return expiresAt == null
                    || expiresAt.isBefore(LocalDateTime.now());
        }
    }

    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    private final String publicFormUrl;
    private final int validDays;

    public FormLinkService(
            JdbcTemplate jdbc,
            @Value("${app.public-form-url:http://localhost:4200/form}")
            String publicFormUrl,
            @Value("${app.form-link-days:7}")
            int validDays) {

        if (publicFormUrl == null || publicFormUrl.isBlank()) {
            throw new IllegalArgumentException(
                    "Public form URL cannot be empty.");
        }

        this.jdbc = jdbc;

        this.publicFormUrl = publicFormUrl.endsWith("/")
                ? publicFormUrl.substring(0, publicFormUrl.length() - 1)
                : publicFormUrl;

        this.validDays = validDays;
    }

    /**
     * Returns the general Angular quotation form URL.
     */
    public String publicUrl() {
        return publicFormUrl;
    }

    /**
     * Returns a secure token-based form URL.
     */
    public String url(FormLink link) {

        if (link == null || link.token() == null
                || link.token().isBlank()) {
            return publicFormUrl;
        }

        return publicFormUrl + "?token=" + link.token();
    }

    /**
     * Returns the direct form URL for a recognised insurance type.
     */
    public String urlForInsuranceType(String insuranceType) {

        if (insuranceType == null || insuranceType.isBlank()) {
            return publicFormUrl;
        }

        String type = insuranceType.trim().toUpperCase(Locale.ROOT);

        if (!type.matches("[A-Z0-9_-]+")) {
            return publicFormUrl;
        }

        return publicFormUrl + "/" + type;
    }

    /**
     * Creates or reuses a valid database-backed form link.
     * A link currently being processed cannot be reused.
     */
    @Transactional
    public FormLink create(
            Long clientId,
            Long requestId,
            String insuranceType) {

        List<FormLink> existing = jdbc.query(
                "SELECT * FROM form_links "
                        + "WHERE client_id <=> ? "
                        + "AND quotation_request_id <=> ? "
                        + "AND insurance_type <=> ? "
                        + "AND used_at IS NULL "
                        + "AND processing_at IS NULL "
                        + "AND expires_at > ? "
                        + "ORDER BY id DESC LIMIT 1",
                FormLinkService::map,
                clientId,
                requestId,
                insuranceType,
                LocalDateTime.now());

        if (!existing.isEmpty()) {
            return existing.get(0);
        }

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);

        String token = HexFormat.of().formatHex(bytes);

        jdbc.update(
                "INSERT INTO form_links "
                        + "(token, client_id, quotation_request_id, "
                        + "insurance_type, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                token,
                clientId,
                requestId,
                insuranceType,
                LocalDateTime.now().plusDays(validDays));

        return find(token).orElseThrow();
    }

    /**
     * Finds a form link using its secure token.
     */
    public Optional<FormLink> find(String token) {

        if (token == null
                || !token.matches("^[0-9a-f]{64}$")) {
            return Optional.empty();
        }

        return jdbc.query(
                "SELECT * FROM form_links WHERE token = ?",
                FormLinkService::map,
                token)
                .stream()
                .findFirst();
    }

    /**
     * Atomically claims a form link for submission.
     *
     * Only one simultaneous request can successfully claim it.
     *
     * Returns true if this request acquired the claim.
     * Returns false if the link is expired, already used,
     * or currently being processed.
     */
    @Transactional
    public boolean claimForProcessing(long id) {

        int updated = jdbc.update(
                "UPDATE form_links "
                        + "SET processing_at = NOW() "
                        + "WHERE id = ? "
                        + "AND used_at IS NULL "
                        + "AND processing_at IS NULL "
                        + "AND expires_at > NOW()",
                id);

        return updated == 1;
    }

    /**
     * Consumes a successfully processed form link.
     *
     * The link must have an active processing claim.
     */
    @Transactional
    public void markUsed(long id) {

        int updated = jdbc.update(
                "UPDATE form_links "
                        + "SET used_at = NOW(), processing_at = NULL "
                        + "WHERE id = ? "
                        + "AND used_at IS NULL "
                        + "AND processing_at IS NOT NULL",
                id);

        if (updated != 1) {
            throw new IllegalStateException(
                    "Unable to consume form link. "
                            + "The processing claim is missing or the link was already used.");
        }
    }

    /**
     * Releases a processing claim after an unsuccessful submission.
     * Does not release a link that has already been consumed.
     */
    @Transactional
    public void releaseProcessingClaim(long id) {

        jdbc.update(
                "UPDATE form_links "
                        + "SET processing_at = NULL "
                        + "WHERE id = ? "
                        + "AND used_at IS NULL "
                        + "AND processing_at IS NOT NULL",
                id);
    }

    @Transactional
    public void attachRequest(long id, long requestId) {

        jdbc.update(
                "UPDATE form_links "
                        + "SET quotation_request_id = ? "
                        + "WHERE id = ?",
                requestId,
                id);
    }

    private static FormLink map(
            java.sql.ResultSet rs,
            int n) throws java.sql.SQLException {

        java.sql.Timestamp expiresTimestamp =
                rs.getTimestamp("expires_at");

        java.sql.Timestamp usedTimestamp =
                rs.getTimestamp("used_at");

        return new FormLink(
                rs.getLong("id"),
                rs.getString("token"),
                (Long) rs.getObject("client_id"),
                (Long) rs.getObject("quotation_request_id"),
                rs.getString("insurance_type"),
                expiresTimestamp == null
                        ? null
                        : expiresTimestamp.toLocalDateTime(),
                usedTimestamp == null
                        ? null
                        : usedTimestamp.toLocalDateTime());
    }
}
