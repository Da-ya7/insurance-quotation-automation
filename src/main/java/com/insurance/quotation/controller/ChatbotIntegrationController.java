
// package com.insurance.quotation.controller;

// import java.nio.charset.StandardCharsets;
// import java.security.MessageDigest;
// import java.time.LocalDateTime;

// import org.springframework.beans.factory.annotation.Value;
// import org.springframework.http.CacheControl;
// import org.springframework.http.ContentDisposition;
// import org.springframework.http.HttpHeaders;
// import org.springframework.http.HttpStatus;
// import org.springframework.http.MediaType;
// import org.springframework.http.ResponseEntity;
// import org.springframework.web.bind.annotation.GetMapping;
// import org.springframework.web.bind.annotation.PathVariable;
// import org.springframework.web.bind.annotation.PostMapping;
// import org.springframework.web.bind.annotation.RequestBody;
// import org.springframework.web.bind.annotation.RequestHeader;
// import org.springframework.web.bind.annotation.RequestMapping;
// import org.springframework.web.bind.annotation.RequestParam;
// import org.springframework.web.bind.annotation.RestController;
// import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

// import com.insurance.quotation.dto.request.QuotationFormRequest;
// import com.insurance.quotation.service.submission.FormSubmissionService;
// import com.insurance.quotation.service.submission.FormSubmissionService.ChatbotPdf;

// import jakarta.validation.Valid;

// @RestController
// @RequestMapping("/api/integration/chatbot")
// public class ChatbotIntegrationController {

//     private final FormSubmissionService submissionService;

//     @Value("${app.chatbot.api-key:}")
//     private String configuredApiKey;

//     public ChatbotIntegrationController(
//             FormSubmissionService submissionService) {
//         this.submissionService = submissionService;
//     }

//     public record ChatbotQuotationResponse(
//             String status,
//             String quotationNumber,
//             String pdfUrl,
//             String pdfAccessToken,
//             LocalDateTime pdfAccessExpiresAt,
//             String message) {
//     }

//     /**
//      * Submit a quotation from the chatbot.
//      *
//      * PDF -> Returns PDF bytes directly.
//      * URL -> Returns a secure download URL and access token.
//      */
//     @PostMapping("/quotation")
//     public ResponseEntity<?> submitQuotation(
//             @RequestHeader(
//                     value = "X-API-Key",
//                     required = false) String suppliedApiKey,

//             @RequestParam(
//                     name = "responseType",
//                     defaultValue = "PDF") String responseType,

//             @Valid @RequestBody QuotationFormRequest form) {

//         if (!isValidApiKey(suppliedApiKey)) {
//             return ResponseEntity
//                     .status(HttpStatus.UNAUTHORIZED)
//                     .body("Invalid chatbot API key.");
//         }

//         if (!"PDF".equalsIgnoreCase(responseType)
//                 && !"URL".equalsIgnoreCase(responseType)) {
//             return ResponseEntity
//                     .badRequest()
//                     .body("Invalid responseType. Use PDF or URL.");
//         }

//         FormSubmissionService.SubmissionResult result =
//                 submissionService.submitFromChatbot(form);

//         if (!"QUOTATION_GENERATED".equals(result.status())) {
//             return ResponseEntity.ok(result);
//         }

//         if (result.quotationId() == null
//                 || result.pdfAccessToken() == null) {
//             return ResponseEntity
//                     .status(HttpStatus.INTERNAL_SERVER_ERROR)
//                     .body("Secure PDF access could not be generated.");
//         }

//         // OPTION 1: Return the PDF directly.
//         if ("PDF".equalsIgnoreCase(responseType)) {

//             try {
//                 ChatbotPdf pdf =
//                         submissionService.getChatbotQuotationPdf(
//                                 result.quotationId(),
//                                 result.pdfAccessToken());

//                 return createPdfResponse(pdf, true);

//             } catch (SecurityException ex) {
//                 return ResponseEntity
//                         .status(HttpStatus.FORBIDDEN)
//                         .body("PDF access is invalid or expired.");
//             }
//         }

//         // OPTION 2: Return a secure PDF URL and separate access token.
//         String pdfUrl =
//                 ServletUriComponentsBuilder
//                         .fromCurrentContextPath()
//                         .path("/api/integration/chatbot/quotation/")
//                         .path(String.valueOf(result.quotationId()))
//                         .path("/pdf")
//                         .toUriString();

//         ChatbotQuotationResponse response =
//                 new ChatbotQuotationResponse(
//                         "QUOTATION_GENERATED",
//                         result.quotationNumber(),
//                         pdfUrl,
//                         result.pdfAccessToken(),
//                         result.pdfAccessExpiresAt(),
//                         "Quotation PDF generated successfully. "
//                                 + "Send the PDF access token in the "
//                                 + "X-PDF-Access-Token header when downloading.");

//         return ResponseEntity.ok(response);
//     }

//     /**
//      * Download PDF using:
//      * 1. X-API-Key
//      * 2. X-PDF-Access-Token
//      *
//      * The token is never placed in the URL.
//      */
//     @GetMapping("/quotation/{quotationId}/pdf")
//     public ResponseEntity<?> downloadQuotationPdf(
//             @RequestHeader(
//                     value = "X-API-Key",
//                     required = false) String suppliedApiKey,

//             @RequestHeader(
//                     value = "X-PDF-Access-Token",
//                     required = false) String pdfAccessToken,

//             @PathVariable Long quotationId) {

//         if (!isValidApiKey(suppliedApiKey)) {
//             return ResponseEntity
//                     .status(HttpStatus.UNAUTHORIZED)
//                     .body("Invalid chatbot API key.");
//         }

//         if (pdfAccessToken == null || pdfAccessToken.isBlank()) {
//             return ResponseEntity
//                     .status(HttpStatus.UNAUTHORIZED)
//                     .body("PDF access token is required.");
//         }

//         try {
//             ChatbotPdf pdf =
//                     submissionService.getChatbotQuotationPdf(
//                             quotationId,
//                             pdfAccessToken);

//             return createPdfResponse(pdf, false);

//         } catch (SecurityException ex) {
//             return ResponseEntity
//                     .status(HttpStatus.FORBIDDEN)
//                     .body("PDF access is invalid, expired, or revoked.");
//         }
//     }

//     /**
//      * Build a PDF response without caching.
//      */
//     private ResponseEntity<byte[]> createPdfResponse(
//             ChatbotPdf pdf,
//             boolean inline) {

//         HttpHeaders headers = new HttpHeaders();

//         headers.setContentType(MediaType.APPLICATION_PDF);

//         ContentDisposition disposition = inline
//                 ? ContentDisposition.inline()
//                         .filename(pdf.fileName())
//                         .build()
//                 : ContentDisposition.attachment()
//                         .filename(pdf.fileName())
//                         .build();

//         headers.setContentDisposition(disposition);
//         headers.setCacheControl(CacheControl.noStore());
//         headers.setContentLength(pdf.bytes().length);

//         return new ResponseEntity<>(
//                 pdf.bytes(),
//                 headers,
//                 HttpStatus.OK);
//     }

//     /**
//      * Constant-time API key comparison.
//      */
//     private boolean isValidApiKey(String suppliedApiKey) {

//         if (configuredApiKey == null
//                 || configuredApiKey.isBlank()
//                 || suppliedApiKey == null
//                 || suppliedApiKey.isBlank()) {
//             return false;
//         }

//         return MessageDigest.isEqual(
//                 configuredApiKey.getBytes(StandardCharsets.UTF_8),
//                 suppliedApiKey.getBytes(StandardCharsets.UTF_8));
//     }
// }





package com.insurance.quotation.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.insurance.quotation.dto.request.QuotationFormRequest;
import com.insurance.quotation.service.submission.FormSubmissionService;
import com.insurance.quotation.service.submission.FormSubmissionService.ChatbotPdf;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/integration/chatbot")
public class ChatbotIntegrationController {

    private final FormSubmissionService submissionService;

    @Value("${app.chatbot.api-key:}")
    private String configuredApiKey;

    public ChatbotIntegrationController(
            FormSubmissionService submissionService) {

        this.submissionService = submissionService;
    }

    public record ChatbotQuotationResponse(
            String status,
            String quotationNumber,
            String pdfUrl,
            String message) {
    }

    /**
     * Submit a quotation from the chatbot.
     *
     * responseType=PDF -> returns the actual PDF bytes.
     * responseType=URL -> returns JSON containing a download URL.
     *
     * Default responseType is PDF.
     */
    @PostMapping("/quotation")
    public ResponseEntity<?> submitQuotation(
            @RequestHeader(
                    value = "X-API-Key",
                    required = false
            ) String suppliedApiKey,

            @RequestParam(
                    name = "responseType",
                    defaultValue = "PDF"
            ) String responseType,

            @Valid @RequestBody QuotationFormRequest form) {

        if (!isValidApiKey(suppliedApiKey)) {
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid chatbot API key.");
        }

        if (!"PDF".equalsIgnoreCase(responseType)
                && !"URL".equalsIgnoreCase(responseType)) {

            return ResponseEntity
                    .badRequest()
                    .body("Invalid responseType. Use PDF or URL.");
        }

        FormSubmissionService.SubmissionResult result =
                submissionService.submitFromChatbot(form);

        // Return normal business validation/error results as JSON.
        if (!"QUOTATION_GENERATED".equals(result.status())) {
            return ResponseEntity.ok(result);
        }

        // -------------------------------------------------
        // OPTION 1: RETURN ACTUAL PDF BYTES
        // -------------------------------------------------

        if ("PDF".equalsIgnoreCase(responseType)) {

            ChatbotPdf pdf =
                    submissionService.getChatbotQuotationPdf(
                            result.requestId());

            HttpHeaders headers = new HttpHeaders();

            headers.setContentType(MediaType.APPLICATION_PDF);

            headers.setContentDisposition(
                    ContentDisposition.inline()
                            .filename(pdf.fileName())
                            .build());

            headers.setCacheControl(CacheControl.noStore());

            headers.setContentLength(pdf.bytes().length);

            return new ResponseEntity<>(
                    pdf.bytes(),
                    headers,
                    HttpStatus.OK);
        }

        // -------------------------------------------------
        // OPTION 2: RETURN DOWNLOAD URL AS JSON
        // -------------------------------------------------

        String pdfUrl =
                ServletUriComponentsBuilder
                        .fromCurrentContextPath()
                        .path("/api/integration/chatbot/quotation/")
                        .path(String.valueOf(result.requestId()))
                        .path("/pdf")
                        .toUriString();

        ChatbotQuotationResponse response =
                new ChatbotQuotationResponse(
                        "QUOTATION_GENERATED",
                        result.quotationNumber(),
                        pdfUrl,
                        "Quotation PDF generated successfully.");

        return ResponseEntity.ok(response);
    }

    /**
     * Authenticated PDF download endpoint.
     *
     * The chatbot must send X-API-Key again when downloading.
     */
    @GetMapping("/quotation/{requestId}/pdf")
    public ResponseEntity<?> downloadQuotationPdf(
            @RequestHeader(
                    value = "X-API-Key",
                    required = false
            ) String suppliedApiKey,

            @PathVariable Long requestId) {

        if (!isValidApiKey(suppliedApiKey)) {
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid chatbot API key.");
        }

        ChatbotPdf pdf =
                submissionService.getChatbotQuotationPdf(requestId);

        HttpHeaders headers = new HttpHeaders();

        headers.setContentType(MediaType.APPLICATION_PDF);

        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename(pdf.fileName())
                        .build());

        headers.setCacheControl(CacheControl.noStore());

        headers.setContentLength(pdf.bytes().length);

        return new ResponseEntity<>(
                pdf.bytes(),
                headers,
                HttpStatus.OK);
    }

    /**
     * Constant-time API key comparison.
     */
    private boolean isValidApiKey(String suppliedApiKey) {

        if (configuredApiKey == null
                || configuredApiKey.isBlank()
                || suppliedApiKey == null
                || suppliedApiKey.isBlank()) {

            return false;
        }

        return MessageDigest.isEqual(
                configuredApiKey.getBytes(StandardCharsets.UTF_8),
                suppliedApiKey.getBytes(StandardCharsets.UTF_8));
    }
}