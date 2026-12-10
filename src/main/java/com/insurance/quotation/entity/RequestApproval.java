
package com.insurance.quotation.entity;

import java.time.LocalDateTime;

import com.insurance.quotation.entity.enums.ApprovalStatus;

import jakarta.persistence.*;

@Entity
@Table(name = "request_approvals")
public class RequestApproval {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    private QuotationRequest quotationRequest;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by", nullable = false)
    private User requestedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by")
    private User decidedBy;

    // Admin assigned to review this approval request
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_admin")
    private User assignedAdmin;

    // Viewer assigned to make the final decision
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_viewer")
    private User assignedViewer;

    // Admin's recommendation
    @Enumerated(EnumType.STRING)
    @Column(name = "admin_recommendation")
    private ApprovalStatus adminRecommendation;

    @Column(name = "admin_recommendation_comments", columnDefinition = "TEXT")
    private String adminRecommendationComments;

    @Column(name = "admin_recommended_at")
    private LocalDateTime adminRecommendedAt;

    // Final decision made by Viewer
    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false)
    private ApprovalStatus approvalStatus = ApprovalStatus.PENDING;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "comments", columnDefinition = "TEXT")
    private String comments;

    @PrePersist
    protected void onCreate() {
        if (requestedAt == null) {
            requestedAt = LocalDateTime.now();
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public QuotationRequest getQuotationRequest() {
        return quotationRequest;
    }

    public void setQuotationRequest(QuotationRequest quotationRequest) {
        this.quotationRequest = quotationRequest;
    }

    public User getRequestedBy() {
        return requestedBy;
    }

    public void setRequestedBy(User requestedBy) {
        this.requestedBy = requestedBy;
    }

    public User getDecidedBy() {
        return decidedBy;
    }

    public void setDecidedBy(User decidedBy) {
        this.decidedBy = decidedBy;
    }

    public User getAssignedAdmin() {
        return assignedAdmin;
    }

    public void setAssignedAdmin(User assignedAdmin) {
        this.assignedAdmin = assignedAdmin;
    }

    public User getAssignedViewer() {
        return assignedViewer;
    }

    public void setAssignedViewer(User assignedViewer) {
        this.assignedViewer = assignedViewer;
    }

    public ApprovalStatus getAdminRecommendation() {
        return adminRecommendation;
    }

    public void setAdminRecommendation(ApprovalStatus adminRecommendation) {
        this.adminRecommendation = adminRecommendation;
    }

    public String getAdminRecommendationComments() {
        return adminRecommendationComments;
    }

    public void setAdminRecommendationComments(String adminRecommendationComments) {
        this.adminRecommendationComments = adminRecommendationComments;
    }

    public LocalDateTime getAdminRecommendedAt() {
        return adminRecommendedAt;
    }

    public void setAdminRecommendedAt(LocalDateTime adminRecommendedAt) {
        this.adminRecommendedAt = adminRecommendedAt;
    }

    public ApprovalStatus getApprovalStatus() {
        return approvalStatus;
    }

    public void setApprovalStatus(ApprovalStatus approvalStatus) {
        this.approvalStatus = approvalStatus;
    }

    public LocalDateTime getRequestedAt() {
        return requestedAt;
    }

    public void setRequestedAt(LocalDateTime requestedAt) {
        this.requestedAt = requestedAt;
    }

    public LocalDateTime getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(LocalDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }

    public String getComments() {
        return comments;
    }

    public void setComments(String comments) {
        this.comments = comments;
    }
}
