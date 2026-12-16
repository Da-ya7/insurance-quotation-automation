
package com.insurance.quotation.service.quotation;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Optional;

import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.mailbox.OutboundMailer;
import com.insurance.quotation.repository.QuotationRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class QuotationResponseServiceTest {

    @Mock
    private QuotationRepository quotationRepository;

    @Mock
    private OutboundMailer outboundMailer;

    @InjectMocks
    private QuotationResponseService service;

    private Quotation quotation;

    private static final String TOKEN = "test-response-token";

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(
                service,
                "responseDeadlineMinutes",
                10
        );

        quotation = new Quotation();
        quotation.setQuotationNumber("IQ-TEST-001");
        quotation.setResponseStatus("PENDING");
        quotation.setResponseToken(TOKEN);
        quotation.setResponseTokenExpiresAt(
                LocalDateTime.now().plusMinutes(10)
        );
    }

    @Test
    void nullTokenReturnsInvalidToken() {
        assertEquals(
                QuotationResponseService.ResponseResult.INVALID_TOKEN,
                service.respond(null, "ACCEPT")
        );

        verifyNoInteractions(quotationRepository);
    }

    @Test
    void blankTokenReturnsInvalidToken() {
        assertEquals(
                QuotationResponseService.ResponseResult.INVALID_TOKEN,
                service.respond("  ", "ACCEPT")
        );

        verifyNoInteractions(quotationRepository);
    }

    @Test
    void blankDecisionReturnsInvalidResponse() {
        assertEquals(
                QuotationResponseService.ResponseResult.INVALID_RESPONSE,
                service.respond(TOKEN, " ")
        );

        verifyNoInteractions(quotationRepository);
    }

    @Test
    void unsupportedDecisionReturnsInvalidResponse() {
        assertEquals(
                QuotationResponseService.ResponseResult.INVALID_RESPONSE,
                service.respond(TOKEN, "MAYBE")
        );

        verifyNoInteractions(quotationRepository);
    }

    @Test
    void unknownTokenReturnsInvalidToken() {
        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.empty());

        assertEquals(
                QuotationResponseService.ResponseResult.INVALID_TOKEN,
                service.respond(TOKEN, "ACCEPT")
        );
    }

    @Test
    void expiredTokenIsRevoked() {
        quotation.setResponseTokenExpiresAt(
                LocalDateTime.now().minusMinutes(1)
        );

        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.EXPIRED,
                service.respond(TOKEN, "ACCEPT")
        );

        assertNull(quotation.getResponseToken());
        assertNull(quotation.getResponseTokenExpiresAt());

        verify(quotationRepository).save(quotation);
    }

    @Test
    void missingExpiryIsRejectedAndTokenIsRevoked() {
        quotation.setResponseTokenExpiresAt(null);

        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.EXPIRED,
                service.respond(TOKEN, "ACCEPT")
        );

        assertNull(quotation.getResponseToken());
        assertNull(quotation.getResponseTokenExpiresAt());

        verify(quotationRepository).save(quotation);
    }

    @Test
    void closedQuotationCannotReceiveResponse() {
        quotation.setClosedAt(LocalDateTime.now());
        quotation.setClosureReason("NO_RESPONSE");

        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.CLOSED,
                service.respond(TOKEN, "ACCEPT")
        );

        verify(quotationRepository, never()).save(any());
    }

    @Test
    void acceptanceIsRecordedAndTokenRemainsAvailableForRepeatedClicks() {
        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.ACCEPTED,
                service.respond(TOKEN, "ACCEPT")
        );

        assertEquals("ACCEPTED", quotation.getResponseStatus());
        assertNotNull(quotation.getResponseAt());

        // Acceptance deliberately retains the token.
        assertEquals(TOKEN, quotation.getResponseToken());
        assertNotNull(quotation.getResponseTokenExpiresAt());

        verify(quotationRepository).save(quotation);

        assertEquals(
                QuotationResponseService.ResponseResult.ALREADY_ACCEPTED,
                service.respond(TOKEN, "ACCEPT")
        );

        assertEquals(
                QuotationResponseService.ResponseResult.ALREADY_ACCEPTED,
                service.respond(TOKEN, "REJECT")
        );
    }

    @Test
    void rejectionClosesQuotationAndRevokesToken() {
        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.REJECTED,
                service.respond(TOKEN, "REJECT")
        );

        assertEquals("REJECTED", quotation.getResponseStatus());
        assertNotNull(quotation.getResponseAt());
        assertNotNull(quotation.getClosedAt());
        assertEquals("REJECTED", quotation.getClosureReason());

        assertNull(quotation.getResponseToken());
        assertNull(quotation.getResponseTokenExpiresAt());

        verify(quotationRepository).save(quotation);
    }

    @Test
    void existingAcceptedStatusCannotBeChanged() {
        quotation.setResponseStatus("ACCEPTED");

        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.ALREADY_ACCEPTED,
                service.respond(TOKEN, "REJECT")
        );

        verify(quotationRepository, never()).save(any());
    }

    @Test
    void existingRejectedStatusCannotBeChanged() {
        quotation.setResponseStatus("REJECTED");

        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.ALREADY_REJECTED,
                service.respond(TOKEN, "ACCEPT")
        );

        verify(quotationRepository, never()).save(any());
    }

    @Test
    void otherNonPendingStatusReturnsAlreadyResponded() {
        quotation.setResponseStatus("PROCESSING");

        when(quotationRepository.findByResponseTokenForUpdate(TOKEN))
                .thenReturn(Optional.of(quotation));

        assertEquals(
                QuotationResponseService.ResponseResult.ALREADY_RESPONDED,
                service.respond(TOKEN, "ACCEPT")
        );
    }

    @Test
    void existingTokenWithMissingExpiryIsBackfilled() {
        LocalDateTime sentAt = LocalDateTime.now().minusMinutes(2);

        quotation.setSentAt(sentAt);
        quotation.setResponseTokenExpiresAt(null);

        String result = service.ensureResponseToken(quotation);

        assertEquals(TOKEN, result);

        assertEquals(
                sentAt.plusMinutes(10),
                quotation.getResponseTokenExpiresAt()
        );

        verify(quotationRepository).save(quotation);
    }

    @Test
    void ensureResponseTokenGeneratesSecureTokenWhenMissing() {
        quotation.setResponseToken(null);

        String result = service.ensureResponseToken(quotation);

        assertNotNull(result);
        assertEquals(64, result.length());
        assertTrue(result.matches("[0-9a-f]{64}"));

        assertEquals(result, quotation.getResponseToken());

        verify(quotationRepository).save(quotation);
    }

    @Test
    void expiredExistingTokenCannotBeReused() {
        quotation.setResponseTokenExpiresAt(
                LocalDateTime.now().minusMinutes(1)
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.ensureResponseToken(quotation)
        );

        assertEquals(TOKEN, quotation.getResponseToken());
    }

    @Test
    void setResponseTokenExpiryUsesConfiguredDeadline() {
        LocalDateTime sentAt = LocalDateTime.now();

        service.setResponseTokenExpiry(quotation, sentAt);

        assertEquals(
                sentAt.plusMinutes(10),
                quotation.getResponseTokenExpiresAt()
        );
    }

    @Test
    void setResponseTokenExpiryRejectsMissingInputs() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.setResponseTokenExpiry(null, LocalDateTime.now())
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.setResponseTokenExpiry(quotation, null)
        );

        quotation.setResponseToken(null);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.setResponseTokenExpiry(
                        quotation,
                        LocalDateTime.now()
                )
        );
    }
}

