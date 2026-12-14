
import {
  ChangeDetectorRef,
  Component,
  OnInit,
  inject
} from '@angular/core';

import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

import {
  ApiService,
  ManagedUser,
  ViewerUserManagementPermissions,
  RequestApprovalDto,
  RequestDto
} from '../core/api.service';

import { currentRole } from '../core/auth';
import { errorMessage } from '../core/http-error';

@Component({
  selector: 'app-viewer-user-management',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule
  ],
  templateUrl: './viewer-user-management.html',
  styleUrl: './viewer-user-management.css'
})
export class ViewerUserManagement implements OnInit {

  private api = inject(ApiService);
  private cdr = inject(ChangeDetectorRef);

  users: ManagedUser[] = [];

  // Box 1: First Approval - Send to Admin
  firstApprovalRequests: RequestDto[] = [];

  // Box 2: Admin Final Review - Viewer Decision
  approvals: RequestApprovalDto[] = [];

  loading = false;
  firstApprovalLoading = false;
  approvalsLoading = false;
  saving = false;

  submittingRequestId: number | null = null;
  decidingApprovalId: number | null = null;
  deletingUserId: number | null = null;

  error = '';
  success = '';

  userToDelete: ManagedUser | null = null;

  // SEND TO ADMIN CONFIRMATION
  requestToSubmit: RequestDto | null = null;

  // FINAL APPROVAL / REJECTION CONFIRMATION
  approvalToDecide: RequestApprovalDto | null = null;
  pendingDecision: 'APPROVED' | 'REJECTED' | null = null;

  canCreateUsers = false;
  permissionsLoading = false;

  form = {
    name: '',
    email: '',
    password: ''
  };

  get isViewer(): boolean {
    return currentRole()
      .toUpperCase()
      .replace('ROLE_', '') === 'VIEWER';
  }

  get accountCount(): number {
    return this.users.length;
  }

  get firstApprovalCount(): number {
    return this.firstApprovalRequests.length;
  }

  get pendingApprovalCount(): number {
    return this.approvals.filter(
      approval => this.canMakeFinalDecision(approval)
    ).length;
  }

  ngOnInit(): void {
    if (!this.isViewer) {
      this.error = 'You do not have permission to access this page.';
      return;
    }

    this.loadPermissions();
    this.loadUsers();
    this.loadFirstApprovalRequests();
    this.loadApprovals();
  }

  loadPermissions(): void {
    if (!this.isViewer) return;

    this.permissionsLoading = true;

    this.api.viewerUserManagementPermissions().subscribe({
      next: (permissions: ViewerUserManagementPermissions) => {
        this.canCreateUsers = permissions?.canCreateUsers === true;
        this.permissionsLoading = false;
        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.canCreateUsers = false;
        this.permissionsLoading = false;
        this.error = errorMessage(
          err,
          'Could not load your account permissions.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  loadUsers(): void {
    if (!this.isViewer || this.loading) return;

    this.loading = true;
    this.error = '';

    this.api.managedUsers().subscribe({
      next: (users: ManagedUser[]) => {
        this.users = (users ?? []).filter(
          user => user.role?.toUpperCase() === 'VIEWER'
        );

        this.loading = false;
        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.loading = false;
        this.error = errorMessage(
          err,
          'Could not load your Viewer accounts.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // BOX 1: FIRST APPROVAL - SEND TO ADMIN
  // ------------------------------------------------------------

  loadFirstApprovalRequests(): void {
    if (!this.isViewer || this.firstApprovalLoading) return;

    this.firstApprovalLoading = true;

    this.api.eligibleRequests().subscribe({
      next: (requests: RequestDto[]) => {
        this.firstApprovalRequests = requests ?? [];
        this.firstApprovalLoading = false;
        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.firstApprovalLoading = false;
        this.error = errorMessage(
          err,
          'Could not load your first approval requests.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  // Open Send to Admin confirmation popup
  submitToAdmin(request: RequestDto): void {
    if (
      !this.isViewer ||
      this.submittingRequestId !== null
    ) return;

    this.error = '';
    this.success = '';

    this.requestToSubmit = request;
    this.cdr.markForCheck();
  }

  // Cancel Send to Admin confirmation
  cancelSubmitConfirmation(): void {
    if (this.submittingRequestId !== null) return;

    this.requestToSubmit = null;
    this.cdr.markForCheck();
  }

  // Execute Send to Admin after confirmation
  confirmSubmitToAdmin(): void {
    if (
      !this.isViewer ||
      !this.requestToSubmit ||
      this.submittingRequestId !== null
    ) return;

    const request = this.requestToSubmit;

    this.error = '';
    this.success = '';
    this.submittingRequestId = request.id;

    this.api.submitForApproval(request.id).subscribe({
      next: () => {
        this.firstApprovalRequests =
          this.firstApprovalRequests.filter(
            item => item.id !== request.id
          );

        this.submittingRequestId = null;
        this.requestToSubmit = null;

        this.success =
          `Quotation request #${request.id} submitted to Admin successfully.`;

        this.loadApprovals();
        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.submittingRequestId = null;
        this.requestToSubmit = null;

        this.error = errorMessage(
          err,
          'Could not submit the request to Admin.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // BOX 2: ADMIN FINAL REVIEW - VIEWER DECISION
  // ------------------------------------------------------------

  loadApprovals(): void {
    if (!this.isViewer || this.approvalsLoading) return;

    this.approvalsLoading = true;

    this.api.myApprovals().subscribe({
      next: (approvals: RequestApprovalDto[]) => {
        this.approvals = approvals ?? [];
        this.approvalsLoading = false;
        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.approvalsLoading = false;
        this.error = errorMessage(
          err,
          'Could not load your final review requests.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  canMakeFinalDecision(approval: RequestApprovalDto): boolean {
    return approval.approvalStatus === 'PENDING'
      && (
        approval.adminRecommendation === 'APPROVED' ||
        approval.adminRecommendation === 'REJECTED'
      );
  }

  // Open Approve / Reject confirmation popup
  makeFinalDecision(
    approval: RequestApprovalDto,
    decision: 'APPROVED' | 'REJECTED'
  ): void {
    if (
      !this.isViewer ||
      this.decidingApprovalId !== null ||
      !this.canMakeFinalDecision(approval)
    ) return;

    this.error = '';
    this.success = '';

    this.approvalToDecide = approval;
    this.pendingDecision = decision;

    this.cdr.markForCheck();
  }

  // Cancel final decision confirmation
  cancelFinalDecisionConfirmation(): void {
    if (this.decidingApprovalId !== null) return;

    this.approvalToDecide = null;
    this.pendingDecision = null;

    this.cdr.markForCheck();
  }

  // Execute final decision after confirmation
  confirmFinalDecision(): void {
    if (
      !this.isViewer ||
      !this.approvalToDecide ||
      !this.pendingDecision ||
      this.decidingApprovalId !== null
    ) return;

    const approval = this.approvalToDecide;
    const decision = this.pendingDecision;

    if (!this.canMakeFinalDecision(approval)) {
      this.approvalToDecide = null;
      this.pendingDecision = null;

      this.error = 'This request is no longer available for a final decision.';
      this.cdr.markForCheck();
      return;
    }

    this.error = '';
    this.success = '';
    this.decidingApprovalId = approval.id;

    this.api.finalizeApproval(
      approval.id,
      decision,
      null
    ).subscribe({
      next: () => {
        // Completed final-review tasks leave Box 2.
        this.approvals = this.approvals.filter(
          item => item.id !== approval.id
        );

        this.decidingApprovalId = null;
        this.approvalToDecide = null;
        this.pendingDecision = null;

        this.success = decision === 'APPROVED'
          ? `Quotation request #${approval.requestId} approved successfully.`
          : `Quotation request #${approval.requestId} rejected successfully.`;

        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.decidingApprovalId = null;
        this.approvalToDecide = null;
        this.pendingDecision = null;

        this.error = errorMessage(
          err,
          'Could not submit your final approval decision.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // REFRESH
  // ------------------------------------------------------------

  refreshAll(): void {
    this.loadUsers();
    this.loadFirstApprovalRequests();
    this.loadApprovals();
  }

  // ------------------------------------------------------------
  // CREATE VIEWER ACCOUNT
  // ------------------------------------------------------------

  createUser(): void {
    if (
      !this.isViewer ||
      !this.canCreateUsers ||
      this.permissionsLoading ||
      this.saving
    ) return;

    this.error = '';
    this.success = '';

    const name = this.form.name.trim();
    const email = this.form.email.trim().toLowerCase();
    const password = this.form.password;

    if (!name || !email || !password) {
      this.error = 'Please complete all fields.';
      return;
    }

    if (password.length < 8) {
      this.error = 'Password must contain at least 8 characters.';
      return;
    }

    this.saving = true;

    this.api.createManagedUser({
      name,
      email,
      password,
      role: 'VIEWER'
    }).subscribe({
      next: () => {
        this.saving = false;
        this.form = {
          name: '',
          email: '',
          password: ''
        };

        this.success = 'Viewer account created successfully.';
        this.refreshUsers();
        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.saving = false;
        this.error = errorMessage(
          err,
          'Could not create Viewer account.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  private refreshUsers(): void {
    if (!this.isViewer) return;

    this.loading = true;

    this.api.managedUsers().subscribe({
      next: (users: ManagedUser[]) => {
        this.users = (users ?? []).filter(
          user => user.role?.toUpperCase() === 'VIEWER'
        );

        this.loading = false;
        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.loading = false;
        this.error = errorMessage(
          err,
          'Account created, but the Viewer list could not be refreshed.'
        );
        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // DELETE VIEWER ACCOUNT
  // ------------------------------------------------------------

  openDeleteConfirmation(user: ManagedUser): void {
    if (!this.isViewer || this.deletingUserId !== null) return;

    this.error = '';
    this.success = '';
    this.userToDelete = user;
    this.cdr.markForCheck();
  }

  cancelDelete(): void {
    if (this.deletingUserId !== null) return;

    this.userToDelete = null;
    this.cdr.markForCheck();
  }

  confirmDelete(): void {
    if (
      !this.isViewer ||
      !this.userToDelete ||
      this.deletingUserId !== null
    ) return;

    const user = this.userToDelete;

    this.error = '';
    this.success = '';
    this.deletingUserId = user.id;

    this.api.deleteManagedUser(user.id).subscribe({
      next: () => {
        this.users = this.users.filter(
          item => item.id !== user.id
        );

        this.deletingUserId = null;
        this.userToDelete = null;

        this.success =
          `Viewer account "${user.name}" deleted successfully.`;

        this.cdr.markForCheck();
      },
      error: (err: unknown) => {
        this.deletingUserId = null;
        this.error = errorMessage(
          err,
          'Could not delete Viewer account.'
        );
        this.cdr.markForCheck();
      }
    });
  }
}
