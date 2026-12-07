
package com.insurance.quotation.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.insurance.quotation.dto.request.QuotationFormRequest;
import com.insurance.quotation.service.submission.FormSubmissionService;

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

    @PostMapping("/quotation")
    public ResponseEntity<?> submitQuotation(
            @RequestHeader(
                    value = "X-API-Key",
                    required = false
            ) String suppliedApiKey,

            @Valid @RequestBody QuotationFormRequest form) {

        // Temporary diagnostics: never print the actual API key.
        System.out.println("CHATBOT KEY CONFIGURED: "
                + (configuredApiKey != null
                && !configuredApiKey.isBlank()));

        System.out.println("CHATBOT CONFIGURED KEY LENGTH: "
                + (configuredApiKey == null
                ? 0 : configuredApiKey.length()));

        System.out.println("CHATBOT RECEIVED KEY LENGTH: "
                + (suppliedApiKey == null
                ? 0 : suppliedApiKey.length()));

        // Reject requests if the server API key is not configured.
        if (configuredApiKey == null
                || configuredApiKey.isBlank()
                || suppliedApiKey == null
                || suppliedApiKey.isBlank()) {

            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid chatbot API key.");
        }

        // Constant-time API key comparison.
        boolean validKey = MessageDigest.isEqual(
                configuredApiKey.getBytes(StandardCharsets.UTF_8),
                suppliedApiKey.getBytes(StandardCharsets.UTF_8)
        );

        // Diagnostic result: true means both keys match.
        System.out.println("CHATBOT API KEY MATCH: " + validKey);

        if (!validKey) {
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid chatbot API key.");
        }

        // Reuse the existing IQAS quotation workflow.
        FormSubmissionService.SubmissionResult result =
                submissionService.submitFromChatbot(form);

        return ResponseEntity.ok(result);
    }
}
