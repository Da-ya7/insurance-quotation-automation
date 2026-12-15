
package com.insurance.quotation.service.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.insurance.quotation.entity.ChatbotPdfAccess;
import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.repository.ChatbotPdfAccessRepository;

@ExtendWith(MockitoExtension.class)
class ChatbotPdfAccessServiceTest {

    @Mock
    private ChatbotPdfAccessRepository accessRepository;

    @InjectMocks
    private ChatbotPdfAccessService accessService;

    private Quotation quotation;

    @BeforeEach
    void setUp() {
        quotation = new Quotation();
        quotation.setId(100L);
        quotation.setPdfPath("test-quotation.pdf");
    }

    @Test
    void issueAccessShouldGenerateSecureTokenAndStoreOnlyHash()
            throws Exception {

        when(accessRepository.save(any(ChatbotPdfAccess.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChatbotPdfAccessService.IssuedPdfAccess issued =
                accessService.issueAccess(quotation);

        assertNotNull(issued.token());
        assertEquals(43, issued.token().length());
        assertTrue(issued.token().matches("[A-Za-z0-9_-]+"));

        assertNotNull(issued.expiresAt());
        assertTrue(issued.expiresAt().isAfter(LocalDateTime.now()));
        assertTrue(issued.expiresAt().isBefore(
                LocalDateTime.now().plusMinutes(16)));

        ArgumentCaptor<ChatbotPdfAccess> captor =
                ArgumentCaptor.forClass(ChatbotPdfAccess.class);

        verify(accessRepository).save(captor.capture());

        ChatbotPdfAccess savedAccess = captor.getValue();

        assertEquals(quotation, savedAccess.getQuotation());
        assertEquals(64, savedAccess.getTokenHash().length());
        assertNotEquals(issued.token(), savedAccess.getTokenHash());

        String expectedHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(issued.token().getBytes(
                                StandardCharsets.UTF_8)));

        assertEquals(expectedHash, savedAccess.getTokenHash());
        assertEquals(issued.expiresAt(), savedAccess.getExpiresAt());
    }

    @Test
    void issueAccessShouldRejectUnsavedQuotation() {

        Quotation unsavedQuotation = new Quotation();
        unsavedQuotation.setPdfPath("test.pdf");

        assertThrows(
                IllegalArgumentException.class,
                () -> accessService.issueAccess(unsavedQuotation));

        verifyNoInteractions(accessRepository);
    }

    @Test
    void issueAccessShouldRejectQuotationWithoutPdf() {

        quotation.setPdfPath(" ");

        assertThrows(
                IllegalStateException.class,
                () -> accessService.issueAccess(quotation));

        verifyNoInteractions(accessRepository);
    }

    @Test
    void validateAccessShouldAcceptValidTokenForCorrectQuotation() {

        String rawToken = "valid-test-token";

        ChatbotPdfAccess access = new ChatbotPdfAccess();
        access.setQuotation(quotation);
        access.setTokenHash(hash(rawToken));
        access.setExpiresAt(LocalDateTime.now().plusMinutes(10));

        when(accessRepository.findByTokenHash(hash(rawToken)))
                .thenReturn(Optional.of(access));

        Long result = accessService.validateAccess(rawToken, 100L);

        assertEquals(100L, result);
    }

    @Test
    void validateAccessShouldRejectInvalidToken() {

        when(accessRepository.findByTokenHash(anyString()))
                .thenReturn(Optional.empty());

        assertThrows(
                SecurityException.class,
                () -> accessService.validateAccess(
                        "invalid-token", 100L));
    }

    @Test
    void validateAccessShouldRejectDifferentQuotationId() {

        String rawToken = "valid-test-token";

        ChatbotPdfAccess access = new ChatbotPdfAccess();
        access.setQuotation(quotation);
        access.setTokenHash(hash(rawToken));
        access.setExpiresAt(LocalDateTime.now().plusMinutes(10));

        when(accessRepository.findByTokenHash(hash(rawToken)))
                .thenReturn(Optional.of(access));

        assertThrows(
                SecurityException.class,
                () -> accessService.validateAccess(rawToken, 200L));
    }

    @Test
    void validateAccessShouldRejectExpiredToken() {

        String rawToken = "expired-test-token";

        ChatbotPdfAccess access = new ChatbotPdfAccess();
        access.setQuotation(quotation);
        access.setTokenHash(hash(rawToken));
        access.setExpiresAt(LocalDateTime.now().minusMinutes(1));

        when(accessRepository.findByTokenHash(hash(rawToken)))
                .thenReturn(Optional.of(access));

        assertThrows(
                SecurityException.class,
                () -> accessService.validateAccess(rawToken, 100L));
    }

    @Test
    void validateAccessShouldRejectRevokedToken() {

        String rawToken = "revoked-test-token";

        ChatbotPdfAccess access = new ChatbotPdfAccess();
        access.setQuotation(quotation);
        access.setTokenHash(hash(rawToken));
        access.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        access.setRevokedAt(LocalDateTime.now());

        when(accessRepository.findByTokenHash(hash(rawToken)))
                .thenReturn(Optional.of(access));

        assertThrows(
                SecurityException.class,
                () -> accessService.validateAccess(rawToken, 100L));
    }

    @Test
    void revokeAccessShouldSetRevokedTimestamp() {

        String rawToken = "token-to-revoke";

        ChatbotPdfAccess access = new ChatbotPdfAccess();
        access.setQuotation(quotation);
        access.setTokenHash(hash(rawToken));

        when(accessRepository.findByTokenHash(hash(rawToken)))
                .thenReturn(Optional.of(access));

        accessService.revokeAccess(rawToken);

        assertNotNull(access.getRevokedAt());
        verify(accessRepository).save(access);
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
