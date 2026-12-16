package com.insurance.quotation.service.quotation;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.mailbox.OutboundMailer;
import com.insurance.quotation.repository.QuotationRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class QuotationReminderServiceTest {

    @Mock
    private QuotationRepository quotationRepository;

    @Mock
    private OutboundMailer outboundMailer;

    @Mock
    private PlatformTransactionManager transactionManager;

    private QuotationReminderService service;
    private Quotation quotation;

    private static final String TOKEN = "test-reminder-token";

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(
                any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());

        service = new QuotationReminderService(
                quotationRepository,
                outboundMailer,
                transactionManager,
                5,
                10
        );

        quotation = new Quotation();
        quotation.setId(100L);
        quotation.setQuotationNumber("IQ-REMINDER-001");
        quotation.setStatus("SENT");
        quotation.setResponseStatus("PENDING");
        quotation.setSentAt(LocalDateTime.now().minusMinutes(11));
        quotation.setPdfPath("quotations/test.pdf");
        quotation.setResponseToken(TOKEN);
        quotation.setResponseTokenExpiresAt(
                LocalDateTime.now().plusMinutes(10)
        );
        quotation.setReminderCount(0);
    }

    @Test
    void expiredQuotationIsClosedAndResponseTokenIsRevoked() {
        when(quotationRepository
                .findByResponseStatusAndClosedAtIsNullAndSentAtIsNotNull(
                        "PENDING"))
                .thenReturn(List.of(quotation));

        when(quotationRepository.findPendingQuotationForUpdate(100L))
                .thenReturn(Optional.of(quotation));

        service.processPendingQuotations();

        assertNotNull(quotation.getClosedAt());
        assertEquals("NO_RESPONSE", quotation.getClosureReason());

        assertNull(quotation.getResponseToken());
        assertNull(quotation.getResponseTokenExpiresAt());

        // Internal response status deliberately remains PENDING.
        assertEquals("PENDING", quotation.getResponseStatus());

        verify(quotationRepository).save(quotation);
    }

    @Test
    void quotationIsNotClosedBeforeResponseDeadline() {
        quotation.setSentAt(LocalDateTime.now().minusMinutes(2));

        when(quotationRepository
                .findByResponseStatusAndClosedAtIsNullAndSentAtIsNotNull(
                        "PENDING"))
                .thenReturn(List.of(quotation));

        when(quotationRepository.findPendingQuotationForUpdate(100L))
                .thenReturn(Optional.of(quotation));

        service.processPendingQuotations();

        assertNull(quotation.getClosedAt());
        assertNull(quotation.getClosureReason());

        assertEquals(TOKEN, quotation.getResponseToken());
        assertNotNull(quotation.getResponseTokenExpiresAt());

        verify(quotationRepository, never()).save(any());
        verifyNoInteractions(outboundMailer);
    }

    @Test
    void missingLockedQuotationIsIgnored() {
        when(quotationRepository
                .findByResponseStatusAndClosedAtIsNullAndSentAtIsNotNull(
                        "PENDING"))
                .thenReturn(List.of(quotation));

        when(quotationRepository.findPendingQuotationForUpdate(100L))
                .thenReturn(Optional.empty());

        service.processPendingQuotations();

        assertNull(quotation.getClosedAt());
        assertEquals(TOKEN, quotation.getResponseToken());

        verify(quotationRepository, never()).save(any());
    }

    @Test
    void invalidReminderConfigurationIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new QuotationReminderService(
                        quotationRepository,
                        outboundMailer,
                        transactionManager,
                        10,
                        10
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new QuotationReminderService(
                        quotationRepository,
                        outboundMailer,
                        transactionManager,
                        0,
                        10
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new QuotationReminderService(
                        quotationRepository,
                        outboundMailer,
                        transactionManager,
                        5,
                        0
                )
        );
    }
}
