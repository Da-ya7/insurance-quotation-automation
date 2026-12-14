
package com.insurance.quotation.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.insurance.quotation.entity.RequestApproval;
import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.enums.ApprovalStatus;
import com.insurance.quotation.service.approval.RequestApprovalService;

@RestController
@RequestMapping("/api/request-approvals")
public class RequestApprovalController {

    private final RequestApprovalService approvalService;

    public RequestApprovalController(
            RequestApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    /**
     * Returns the combined pending count across all three approval stages.
     *
     * 1. First Approval.
     * 2. Admin Recommendation.
     * 3. Final Viewer Approval.
     *
     * The count decreases only after a final APPROVED or REJECTED decision.
     */
    @GetMapping("/pending-count")
    public ResponseEntity<Long> getGlobalPendingApprovalCount() {

        long pendingCount =
                approvalService.getGlobalPendingApprovalCount();

        return ResponseEntity.ok(pendingCount);
    }

    /**
     * Returns all internal approval workflow records.
     *
     * Used by the staff Quotation Requests page to display
     * the current approval stage and final decision-maker.
     */
    @GetMapping("/all-workflows")
    public ResponseEntity<?> getAllApprovalWorkflows(
            Authentication authentication) {

        try {
            List<Map<String, Object>> results =
                    approvalService
                            .getAllApprovalWorkflows(
                                    authentication.getName())
                            .stream()
                            .map(this::toResponse)
                            .toList();

            return ResponseEntity.ok(results);

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());

        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(e.getMessage());
        }
    }

    // VIEWER: VIEW ACCEPTED QUOTATION REQUESTS
    // ASSIGNED TO THE LOGGED-IN VIEWER AND NOT YET SUBMITTED TO ADMIN
    @GetMapping("/eligible-requests")
    public ResponseEntity<?> getEligibleRequests(
            Authentication authentication) {

        try {
            List<Map<String, Object>> results =
                    approvalService
                            .getEligibleRequestsForViewer(
                                    authentication.getName())
                            .stream()
                            .map(this::toEligibleRequestResponse)
                            .toList();

            return ResponseEntity.ok(results);

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());

        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(e.getMessage());
        }
    }

    // VIEWER SUBMITS FOR ADMIN APPROVAL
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

    // ADMIN RECOMMENDATION USING REQUEST ID
    @PostMapping("/requests/{requestId}/decision")
    public ResponseEntity<?> recommendForRequest(
            @PathVariable Long requestId,
            @RequestBody DecisionRequest body,
            Authentication authentication) {

        if (body == null || body.decision() == null) {
            return ResponseEntity.badRequest()
                    .body("Recommendation is required");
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

    // ADMIN: VIEW ONLY THEIR OWN PENDING APPROVALS
    @GetMapping("/pending")
    public ResponseEntity<?> getPendingApprovals(
            Authentication authentication) {

        try {
            List<Map<String, Object>> results =
                    approvalService
                            .getPendingApprovalsForAdmin(
                                    authentication.getName())
                            .stream()
                            .map(this::toResponse)
                            .toList();

            return ResponseEntity.ok(results);

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());

        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(e.getMessage());
        }
    }

    // ADMIN: RECOMMEND FOR A SPECIFIC APPROVAL
    @PutMapping("/{approvalId}/decision")
    public ResponseEntity<?> recommendApproval(
            @PathVariable Long approvalId,
            @RequestBody DecisionRequest body,
            Authentication authentication) {

        if (body == null || body.decision() == null) {
            return ResponseEntity.badRequest()
                    .body("Recommendation is required");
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

    // VIEWER: VIEW THEIR ASSIGNED FINAL-REVIEW APPROVALS
    @GetMapping("/my-approvals")
    public ResponseEntity<?> getMyApprovals(
            Authentication authentication) {

        try {
            List<Map<String, Object>> results =
                    approvalService
                            .getApprovalsForViewer(
                                    authentication.getName())
                            .stream()
                            .map(this::toResponse)
                            .toList();

            return ResponseEntity.ok(results);

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());

        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(e.getMessage());
        }
    }

    // ADMIN: MAKE AN IMMEDIATE FINAL DECISION
    // BYPASSES THE VIEWER FINAL-REVIEW PROCESS
    @PutMapping("/{approvalId}/direct-decision")
    public ResponseEntity<?> directDecision(
            @PathVariable Long approvalId,
            @RequestBody DecisionRequest body,
            Authentication authentication) {

        if (body == null || body.decision() == null) {
            return ResponseEntity.badRequest()
                    .body("Direct decision is required");
        }

        try {
            RequestApproval approval =
                    approvalService.directDecideApproval(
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

    // ASSIGNED FINAL-REVIEW VIEWER: MAKE THE FINAL DECISION
    @PutMapping("/{approvalId}/final-decision")
    public ResponseEntity<?> finalizeApproval(
            @PathVariable Long approvalId,
            @RequestBody DecisionRequest body,
            Authentication authentication) {

        if (body == null || body.decision() == null) {
            return ResponseEntity.badRequest()
                    .body("Final decision is required");
        }

        try {
            RequestApproval approval =
                    approvalService.finalizeApproval(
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

    // RESPONSE FOR FIRST VIEWER APPROVAL BOX
    private Map<String, Object> toEligibleRequestResponse(
            QuotationRequest request) {

        Map<String, Object> response = new HashMap<>();

        response.put("id", request.getId());

        response.put(
                "clientName",
                request.getClient() != null
                        ? request.getClient().getName()
                        : null);

        response.put(
                "clientEmail",
                request.getClient() != null
                        ? request.getClient().getEmail()
                        : null);

        response.put("policyType", request.getPolicyType());
        response.put("insuranceType", request.getPolicyType());
        response.put("purposeOfTravel", request.getPurposeOfTravel());

        response.put(
                "status",
                request.getStatus() != null
                        ? request.getStatus().name()
                        : null);

        response.put(
                "statusLabel",
                request.getStatus() != null
                        ? request.getStatus().name()
                        : null);

        response.put("createdAt", request.getCreatedAt());
        response.put("updatedAt", request.getUpdatedAt());

        return response;
    }

    // RESPONSE FOR ADMIN, FINAL VIEWER AND ALL-WORKFLOW RECORDS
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

        // Original Viewer who submitted the request
        response.put(
                "requestedBy",
                approval.getRequestedBy().getName());

        response.put(
                "requestedByEmail",
                approval.getRequestedBy().getEmail());

        // Admin assigned for recommendation
        response.put(
                "assignedAdmin",
                approval.getAssignedAdmin() != null
                        ? approval.getAssignedAdmin().getName()
                        : null);

        response.put(
                "assignedAdminEmail",
                approval.getAssignedAdmin() != null
                        ? approval.getAssignedAdmin().getEmail()
                        : null);

        // Viewer assigned for final review
        response.put(
                "assignedViewer",
                approval.getAssignedViewer() != null
                        ? approval.getAssignedViewer().getName()
                        : null);

        response.put(
                "assignedViewerEmail",
                approval.getAssignedViewer() != null
                        ? approval.getAssignedViewer().getEmail()
                        : null);

        response.put("approvalStatus", approval.getApprovalStatus());

        response.put(
                "adminRecommendation",
                approval.getAdminRecommendation());

        response.put(
                "adminRecommendationComments",
                approval.getAdminRecommendationComments());

        response.put(
                "adminRecommendedAt",
                approval.getAdminRecommendedAt());

        response.put("requestedAt", approval.getRequestedAt());
        response.put("decidedAt", approval.getDecidedAt());
        response.put("comments", approval.getComments());

        // Final decision-maker name
        response.put(
                "decidedBy",
                approval.getDecidedBy() != null
                        ? approval.getDecidedBy().getName()
                        : null);

        // Final decision-maker role: ADMIN or VIEWER
        response.put(
                "decidedByRole",
                approval.getDecidedBy() != null
                        && approval.getDecidedBy().getRole() != null
                        ? approval.getDecidedBy().getRole().name()
                        : null);

        return response;
    }

    public record DecisionRequest(
            ApprovalStatus decision,
            String comments) {
    }
}
