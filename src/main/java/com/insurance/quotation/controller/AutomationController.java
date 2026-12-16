
package com.insurance.quotation.controller;

import com.insurance.quotation.entity.User;
import com.insurance.quotation.entity.enums.UserRole;
import com.insurance.quotation.repository.UserRepository;
import com.insurance.quotation.service.automation.AutomationService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/automation")
public class AutomationController {

    private final AutomationService automationService;
    private final UserRepository userRepository;

    public AutomationController(
            AutomationService automationService,
            UserRepository userRepository) {
        this.automationService = automationService;
        this.userRepository = userRepository;
    }

    @PostMapping("/process")
    public ResponseEntity<Map<String, String>> processAutomation(
            Authentication authentication) {

        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.FORBIDDEN));

        if (!user.isActive()
                || user.getRole() != UserRole.ADMIN
                || user.getCreatedBy() != null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        automationService.processIncomingEmails();

        return ResponseEntity.ok(
                Map.of(
                        "status", "success",
                        "message", "Incoming email automation processed"
                )
        );
    }
}
