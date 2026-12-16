package com.insurance.quotation.service.quotation;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.enums.RequestStatus;
import com.insurance.quotation.repository.QuotationItemRepository;
import com.insurance.quotation.repository.QuotationRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class QuotationGenerationServiceTest {

    @Mock
    private QuotationCalculationService calculationService;

    @Mock
    private QuotationRepository quotationRepository;

    @Mock
    private QuotationItemRepository quotationItemRepository;

    @Mock
    private QuotationPdfService pdfService;

    private QuotationGenerationService service;
    private QuotationRequest request;

    @BeforeEach
    void setUp() {
        service = new QuotationGenerationService(
                calculationService,
                quotationRepository,
                quotationItemRepository,
                pdfService
        );

        request = new QuotationRequest();
        request.setId(100L);
        request.setStatus(RequestStatus.READY_FOR_QUOTATION);
    }

    private QuotationCalculationService.CalculationResult calculationResult() {
        return new QuotationCalculationService.CalculationResult(
                List.of(new QuotationCalculationService.LineItem(
                        "Travel insurance premium",
                        new BigDecimal("1000.00")
                )),
                new BigDecimal("1000.00"),
                new BigDecimal("180.00"),
                new BigDecimal("1180.00")
        );
    }

    @Test
    void reviseQuotationSupersedesPreviousVersionAndRevokesResponseToken() {
        Quotation previous = new Quotation();
        previous.setId(50L);
        previous.setQuotationRequest(request);
        previous.setVersionNo(2);
        previous.setQuotationNumber("IQ-2026-000100-V2");
        previous.setStatus("SENT");
        previous.setResponseStatus("PENDING");
        previous.setResponseToken("previous-public-response-token");
        previous.setResponseTokenExpiresAt(
                java.time.LocalDateTime.now().plusMinutes(10)
        );

        when(quotationRepository
                .findFirstByQuotationRequestIdOrderByVersionNoDesc(100L))
                .thenReturn(Optional.of(previous));

        when(calculationService.calculate(request))
                .thenReturn(calculationResult());

        when(quotationRepository.save(any(Quotation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Quotation revised = service.reviseQuotation(request);

        assertEquals("SUPERSEDED", previous.getStatus());
        assertNull(previous.getResponseToken());
        assertNull(previous.getResponseTokenExpiresAt());

        assertNotNull(revised);
        assertEquals(3, revised.getVersionNo());
        assertEquals("DRAFT", revised.getStatus());
        assertEquals(request, revised.getQuotationRequest());

        verify(quotationRepository).save(previous);
        verify(quotationRepository, times(2)).save(any(Quotation.class));
        verify(calculationService).calculate(request);
        verify(quotationItemRepository).save(any());
        verify(pdfService).generatePdf(revised);
    }

    @Test
    void reviseQuotationCreatesFirstVersionWhenNoPreviousQuotationExists() {
        when(quotationRepository
                .findFirstByQuotationRequestIdOrderByVersionNoDesc(100L))
                .thenReturn(Optional.empty());

        when(calculationService.calculate(request))
                .thenReturn(calculationResult());

        when(quotationRepository.save(any(Quotation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Quotation generated = service.reviseQuotation(request);

        assertNotNull(generated);
        assertEquals(1, generated.getVersionNo());
        assertEquals("DRAFT", generated.getStatus());
        assertEquals(request, generated.getQuotationRequest());

        verify(quotationRepository).save(generated);
        verify(calculationService).calculate(request);
        verify(pdfService).generatePdf(generated);
    }
}