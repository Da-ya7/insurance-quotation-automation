
package com.insurance.quotation.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import com.insurance.quotation.entity.RequestApproval;
import com.insurance.quotation.entity.enums.ApprovalStatus;
import com.insurance.quotation.repository.RequestApprovalRepository;
import com.insurance.quotation.service.approval.RequestApprovalService;

@RestController
@RequestMapping("/api/request-approvals")
@Transactional
public class RequestApprovalController {

    private final RequestApprovalService approvalService;
    private final RequestApprovalRepository approvalRepository;

    public RequestApprovalController(
            RequestApprovalService approvalService,
            RequestApprovalRepository approvalRepository) {
        this.approvalService = approvalService;
        this.approvalRepository = approvalRepository;
    }

    // =====================================================
    // SUBMIT FOR APPROVAL
    // Viewer: creates pending approval
    // Admin/Approver: approves directly
    // =====================================================

    @PostMapping("/requests/{requestId}/submit")
    public ResponseEntity<?> submitForApproval(
            @PathVariable Long requestId,
            Authentication authentication) {

        try {
            RequestApproval approval =
                    approvalService.submitForApproval(
                            requestId,
                            authentication.getName());

            return ResponseEntity.ok(toResponse(approval));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());

        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(e.getMessage());

        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(e.getMessage());
        }
    }

    // =====================================================
    // ADMIN OR APPROVER DIRECTLY APPROVES OR REJECTS
    // =====================================================

    @PostMapping("/requests/{requestId}/decision")
    public ResponseEntity<?> decideRequestDirectly(
            @PathVariable Long requestId,
            @RequestBody DecisionRequest body,
            Authentication authentication) {

        if (body == null || body.decision() == null) {
            return ResponseEntity.badRequest()
                    .body("Decision is required");
        }

        try {
            RequestApproval approval =
                    approvalService.decideRequestDirectly(
                            requestId,
                            authentication.getName(),
                            body.decision(),
                            body.comments());

            return ResponseEntity.ok(toResponse(approval));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());

        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(e.getMessage());

        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(e.getMessage());
        }
    }

    // =====================================================
    // GET PENDING APPROVALS
    // ADMIN AND APPROVER can view this list
    // =====================================================

    @GetMapping("/pending")
    public ResponseEntity<?> getPendingApprovals(
            Authentication authentication) {

        boolean authorized = authentication.getAuthorities()
                .stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_APPROVER")
                        || authority.getAuthority().equals("ROLE_ADMIN"));

        if (!authorized) {
            return ResponseEntity.status(403)
                    .body("Only Admins and Approvers can view pending approvals");
        }

        List<Map<String, Object>> results =
                approvalRepository
                        .findByApprovalStatusOrderByRequestedAtDesc(
                                ApprovalStatus.PENDING)
                        .stream()
                        .map(this::toResponse)
                        .toList();

        return ResponseEntity.ok(results);
    }

    // =====================================================
    // ADMIN OR APPROVER DECIDES A VIEWER'S PENDING APPROVAL
    // =====================================================

    @PutMapping("/{approvalId}/decision")
    public ResponseEntity<?> decideApproval(
            @PathVariable Long approvalId,
            @RequestBody DecisionRequest body,
            Authentication authentication) {

        if (body == null || body.decision() == null) {
            return ResponseEntity.badRequest()
                    .body("Decision is required");
        }

        try {
            RequestApproval approval =
                    approvalService.decideApproval(
                            approvalId,
                            authentication.getName(),
                            body.decision(),
                            body.comments());

            return ResponseEntity.ok(toResponse(approval));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());

        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(e.getMessage());

        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(e.getMessage());
        }
    }

    // =====================================================
    // RESPONSE FORMAT
    // =====================================================

    private Map<String, Object> toResponse(RequestApproval approval) {

        Map<String, Object> response = new HashMap<>();

        response.put("id", approval.getId());

        response.put(
                "requestId",
                approval.getQuotationRequest().getId());

        response.put(
                "clientName",
                approval.getQuotationRequest()
                        .getClient().getName());

        response.put(
                "requestedBy",
                approval.getRequestedBy().getName());

        response.put(
                "requestedByEmail",
                approval.getRequestedBy().getEmail());

        response.put(
                "approvalStatus",
                approval.getApprovalStatus());

        response.put("requestedAt", approval.getRequestedAt());
        response.put("decidedAt", approval.getDecidedAt());
        response.put("comments", approval.getComments());

        response.put(
                "decidedBy",
                approval.getDecidedBy() != null
                        ? approval.getDecidedBy().getName()
                        : null);

        return response;
    }

    public record DecisionRequest(
            ApprovalStatus decision,
            String comments) {
    }
}
