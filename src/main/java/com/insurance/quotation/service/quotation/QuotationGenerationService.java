
package com.insurance.quotation.service.quotation;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.entity.QuotationItem;
import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.enums.RequestStatus;
import com.insurance.quotation.repository.QuotationItemRepository;
import com.insurance.quotation.repository.QuotationRepository;

@Service
public class QuotationGenerationService {

    private static final Logger log =
            LoggerFactory.getLogger(QuotationGenerationService.class);

    private final QuotationCalculationService calculationService;
    private final QuotationRepository quotationRepository;
    private final QuotationItemRepository quotationItemRepository;
    private final QuotationPdfService pdfService;

    public QuotationGenerationService(
            QuotationCalculationService calculationService,
            QuotationRepository quotationRepository,
            QuotationItemRepository quotationItemRepository,
            QuotationPdfService pdfService) {

        this.calculationService = calculationService;
        this.quotationRepository = quotationRepository;
        this.quotationItemRepository = quotationItemRepository;
        this.pdfService = pdfService;
    }

    /**
     * First quotation for a request.
     * If the request already has a quotation, it is returned.
     */
    @Transactional
    public Quotation generateQuotation(QuotationRequest quotationRequest) {

        long startTime = System.currentTimeMillis();

        java.util.Optional<Quotation> existing = quotationRepository
                .findFirstByQuotationRequestIdOrderByVersionNoDesc(
                        quotationRequest.getId());

        if (existing.isPresent()) {

            log.info(
                    "Existing quotation found for request {}. Lookup took {} ms",
                    quotationRequest.getId(),
                    System.currentTimeMillis() - startTime
            );

            return existing.get();
        }

        return createVersion(quotationRequest, 1);
    }

    /**
     * Create the next quotation version after client details change.
     * The previous version is kept and marked SUPERSEDED.
     * Its public response token is revoked.
     */
    @Transactional
    public Quotation reviseQuotation(QuotationRequest quotationRequest) {

        long startTime = System.currentTimeMillis();

        Quotation latest = quotationRepository
                .findFirstByQuotationRequestIdOrderByVersionNoDesc(
                        quotationRequest.getId())
                .orElse(null);

        if (latest == null) {
            return createVersion(quotationRequest, 1);
        }

        latest.setStatus("SUPERSEDED");

        // Revoke the previous quotation's public response token.
        latest.setResponseToken(null);
        latest.setResponseTokenExpiresAt(null);

        quotationRepository.save(latest);

        log.info(
                "Previous quotation version superseded and response token revoked "
                        + "for request {}. Lookup and update took {} ms",
                quotationRequest.getId(),
                System.currentTimeMillis() - startTime
        );

        return createVersion(
                quotationRequest,
                latest.getVersionNo() + 1
        );
    }

    private Quotation createVersion(
            QuotationRequest quotationRequest,
            int version) {

        long totalStartTime = System.currentTimeMillis();

        if (quotationRequest.getStatus()
                != RequestStatus.READY_FOR_QUOTATION) {

            throw new IllegalStateException(
                    "Quotation can be generated only when request status is READY_FOR_QUOTATION"
            );
        }

        // -------------------------------------------------
        // 1. CALCULATE PREMIUM
        // -------------------------------------------------

        long calculationStartTime = System.currentTimeMillis();

        QuotationCalculationService.CalculationResult calculation =
                calculationService.calculate(quotationRequest);

        log.info(
                "Quotation calculation for request {} took {} ms",
                quotationRequest.getId(),
                System.currentTimeMillis() - calculationStartTime
        );

        // -------------------------------------------------
        // 2. CREATE QUOTATION
        // -------------------------------------------------

        Quotation quotation = new Quotation();

        quotation.setQuotationRequest(quotationRequest);
        quotation.setVersionNo(version);

        if (quotationRequest.getClient() != null) {
            quotation.setClientVersionNo(
                    quotationRequest.getClient().getVersionNo());
        }

        quotation.setQuotationNumber(
                "IQ-" + LocalDateTime.now().getYear()
                        + "-"
                        + String.format("%06d", quotationRequest.getId())
                        + (version > 1 ? "-V" + version : "")
        );

        quotation.setPremiumAmount(calculation.premium());
        quotation.setTaxAmount(calculation.tax());
        quotation.setTotalAmount(calculation.total());
        quotation.setCurrency("INR");
        quotation.setStatus("DRAFT");
        quotation.setCreatedAt(LocalDateTime.now());

        long saveStartTime = System.currentTimeMillis();

        Quotation savedQuotation =
                quotationRepository.save(quotation);

        log.info(
                "Quotation database save for request {} took {} ms",
                quotationRequest.getId(),
                System.currentTimeMillis() - saveStartTime
        );

        // -------------------------------------------------
        // 3. SAVE QUOTATION ITEMS
        // -------------------------------------------------

        long itemsStartTime = System.currentTimeMillis();

        for (QuotationCalculationService.LineItem item :
                calculation.items()) {

            QuotationItem quotationItem =
                    new QuotationItem();

            quotationItem.setQuotation(savedQuotation);
            quotationItem.setDescription(item.description());
            quotationItem.setAmount(item.amount());

            quotationItemRepository.save(quotationItem);
        }

        log.info(
                "Quotation items save for request {} took {} ms",
                quotationRequest.getId(),
                System.currentTimeMillis() - itemsStartTime
        );

        // -------------------------------------------------
        // 4. GENERATE PDF
        // -------------------------------------------------

        long pdfStartTime = System.currentTimeMillis();

        pdfService.generatePdf(savedQuotation);

        log.info(
                "PDF generation for request {} took {} ms",
                quotationRequest.getId(),
                System.currentTimeMillis() - pdfStartTime
        );

        // -------------------------------------------------
        // 5. TOTAL GENERATION TIME
        // -------------------------------------------------

        log.info(
                "Total quotation generation for request {} took {} ms",
                quotationRequest.getId(),
                System.currentTimeMillis() - totalStartTime
        );

        return savedQuotation;
    }
}
