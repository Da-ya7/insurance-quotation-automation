
import {
  ChangeDetectorRef,
  Component,
  OnInit,
  AfterViewInit,
  OnDestroy,
  inject
} from '@angular/core';

import { CommonModule, Location } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, ActivatedRoute } from '@angular/router';
import { HttpClient } from '@angular/common/http';
import { finalize } from 'rxjs/operators';

import {
  ApiService,
  ManagedUser,
  UserRole,
  RequestApprovalDto,
  ViewerUserManagementPermissions
} from '../core/api.service';

import { currentRole } from '../core/auth';
import { errorMessage } from '../core/http-error';

// ------------------------------------------------------------
// USER HIERARCHY
// ------------------------------------------------------------

type HierarchicalManagedUser = ManagedUser & {
  createdById?: number | null;
  createdByName?: string | null;
};

// ------------------------------------------------------------
// VIEWER: ELIGIBLE REQUEST RESPONSE
// ------------------------------------------------------------

interface EligibleViewerRequest {
  id: number;
  clientName?: string;
  clientEmail?: string;
  policyType?: string;
  purpose?: string;
  status?: string;
  createdAt?: string;
  updatedAt?: string;
}

@Component({
  selector: 'app-user-management',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './user-management.html',
  styleUrl: './user-management.css'
})
export class UserManagement implements OnInit, AfterViewInit, OnDestroy {

  private api = inject(ApiService);
  private http = inject(HttpClient);
  private cdr = inject(ChangeDetectorRef);
  private location = inject(Location);
  private router = inject(Router);
  private route = inject(ActivatedRoute);

  private scrollToPendingApprovals = false;
  private scrollRetryCount = 0;
  private scrollTimer: ReturnType<typeof setTimeout> | null = null;

  private approvalNotificationClickHandler = () => {
    if (!this.isAdmin) {
      return;
    }

    this.scrollToPendingApprovals = true;
    this.scrollRetryCount = 0;
    this.schedulePendingApprovalScroll();
  };

  // ------------------------------------------------------------
  // ADMIN DATA
  // ------------------------------------------------------------

  users: HierarchicalManagedUser[] = [];
  pendingApprovals: RequestApprovalDto[] = [];

  // Stores the IDs of expanded parent accounts.
  expandedUserIds = new Set<number>();

  loading = false;
  loadingApprovals = false;
  saving = false;

  canCreateUsers = false;
  permissionsLoading = false;

  updatingUserId: number | null = null;
  deletingUserId: number | null = null;
  decidingApprovalId: number | null = null;

  // Delete confirmation popup
  userToDelete: ManagedUser | null = null;

  // Approval confirmation popup
  approvalToDecide: RequestApprovalDto | null = null;
  approvalDecision: 'APPROVED' | 'REJECTED' | null = null;

  // Separate confirmation state for Admin's immediate final decision.
  directApprovalToDecide: RequestApprovalDto | null = null;
  directApprovalDecision: 'APPROVED' | 'REJECTED' | null = null;

  // ------------------------------------------------------------
  // VIEWER: FIRST APPROVAL DATA
  // ------------------------------------------------------------

  eligibleRequests: EligibleViewerRequest[] = [];

  loadingEligibleRequests = false;

  submittingRequestId: number | null = null;

  // ------------------------------------------------------------
  // COMMON MESSAGES
  // ------------------------------------------------------------

  error = '';
  success = '';

  get pendingApprovalCount(): number {
    return this.pendingApprovals.length;
  }

  readonly roles: UserRole[] = [
    'ADMIN',
    'VIEWER'
  ];

  form = {
    name: '',
    email: '',
    password: '',
    role: 'VIEWER' as UserRole
  };

  // ------------------------------------------------------------
  // ROLE AND PERMISSION CHECKS
  // ------------------------------------------------------------

  get isAdmin(): boolean {
    const role = (currentRole() || '')
      .toUpperCase()
      .replace('ROLE_', '')
      .trim();

    return role === 'ADMIN' || role === 'APPROVER';
  }

  get isMainAdmin(): boolean {
    return (currentRole() || '')
      .toUpperCase()
      .replace('ROLE_', '')
      .trim() === 'ADMIN';
  }

  get isViewer(): boolean {
    return (currentRole() || '')
      .toUpperCase()
      .replace('ROLE_', '')
      .trim() === 'VIEWER';
  }

  get canManageUsers(): boolean {
    return this.isAdmin && this.canCreateUsers;
  }

  get canManageApprovals(): boolean {
    return this.isAdmin;
  }

  // ------------------------------------------------------------
  // USER HIERARCHY HELPERS
  // ------------------------------------------------------------

  // Return top-level users. If a parent is not present in the
  // returned list, show that user as a top-level row as well.
  getRootUsers(): HierarchicalManagedUser[] {
    return this.users.filter(user => {
      if (user.createdById == null) {
        return true;
      }

      return !this.users.some(
        parent => parent.id === user.createdById
      );
    });
  }

  // Return users created by the specified parent account.
  getChildUsers(parentId: number): HierarchicalManagedUser[] {
    return this.users.filter(
      user => user.createdById === parentId
    );
  }

  // Check whether a parent has child accounts.
  hasChildUsers(parentId: number): boolean {
    return this.users.some(
      user => user.createdById === parentId
    );
  }

  // Expand or collapse a parent account.
  toggleUserExpansion(userId: number): void {
    if (this.expandedUserIds.has(userId)) {
      this.expandedUserIds.delete(userId);
    } else {
      this.expandedUserIds.add(userId);
    }

    this.cdr.markForCheck();
  }

  // Check whether a parent is currently expanded.
  isUserExpanded(userId: number): boolean {
    return this.expandedUserIds.has(userId);
  }

  // ------------------------------------------------------------
  // INITIAL LOAD
  // ------------------------------------------------------------

  ngOnInit(): void {

    window.addEventListener(
      'iqas-pending-approval-click',
      this.approvalNotificationClickHandler
    );

    this.route.queryParamMap.subscribe(params => {

      this.scrollToPendingApprovals =
        params.get('section') === 'pending-approvals';

      if (this.scrollToPendingApprovals && this.isAdmin) {
        this.scrollRetryCount = 0;
        this.schedulePendingApprovalScroll();
      }

    });

    if (this.isAdmin) {

      this.loadPermissions();
      this.loadPendingApprovals();

    } else if (this.isViewer) {

      this.loadEligibleRequests();

    } else {

      this.error = 'You do not have permission to access this page.';

    }
  }

  // ------------------------------------------------------------
  // CLEANUP
  // ------------------------------------------------------------

  ngOnDestroy(): void {

    window.removeEventListener(
      'iqas-pending-approval-click',
      this.approvalNotificationClickHandler
    );

    if (this.scrollTimer) {
      clearTimeout(this.scrollTimer);
      this.scrollTimer = null;
    }
  }

  // ------------------------------------------------------------
  // SCROLL AFTER VIEW INITIALIZATION
  // ------------------------------------------------------------

  ngAfterViewInit(): void {
    if (this.scrollToPendingApprovals && this.isAdmin) {
      this.schedulePendingApprovalScroll();
    }
  }

  private schedulePendingApprovalScroll(): void {

    if (!this.scrollToPendingApprovals || !this.isAdmin) {
      return;
    }

    if (this.scrollTimer) {
      clearTimeout(this.scrollTimer);
    }

    this.scrollTimer = setTimeout(() => {
      this.scrollToApprovalSection();
    }, 300);
  }

  private scrollToApprovalSection(): void {

    if (!this.scrollToPendingApprovals || !this.isAdmin) {
      return;
    }

    const section = document.getElementById('pending-approvals');

    if (!section) {

      if (this.scrollRetryCount < 15) {
        this.scrollRetryCount++;

        this.scrollTimer = setTimeout(() => {
          this.scrollToApprovalSection();
        }, 200);
      }

      return;
    }

    let scrollParent: HTMLElement | null = section.parentElement;

    while (scrollParent) {

      const style = window.getComputedStyle(scrollParent);

      const canScroll =
        scrollParent.scrollHeight > scrollParent.clientHeight &&
        style.overflowY !== 'visible';

      if (canScroll) {
        break;
      }

      scrollParent = scrollParent.parentElement;
    }

    if (scrollParent) {

      const sectionPosition =
        section.getBoundingClientRect().top -
        scrollParent.getBoundingClientRect().top +
        scrollParent.scrollTop;

      scrollParent.scrollTo({
        top: sectionPosition - 20,
        behavior: 'smooth'
      });

    } else {

      const sectionPosition =
        section.getBoundingClientRect().top + window.scrollY;

      window.scrollTo({
        top: sectionPosition - 20,
        behavior: 'smooth'
      });

    }
  }

  // ------------------------------------------------------------
  // LOAD MAIN ADMIN PERMISSIONS
  // ------------------------------------------------------------

  private loadPermissions(): void {

    if (!this.isAdmin) {
      return;
    }

    this.permissionsLoading = true;

    this.api.viewerUserManagementPermissions().subscribe({

      next: (permissions: ViewerUserManagementPermissions) => {

        this.canCreateUsers =
          permissions?.canCreateUsers === true;

        this.permissionsLoading = false;

        if (this.canCreateUsers) {
          this.loadUsers();
        } else {
          this.users = [];
          this.expandedUserIds.clear();
        }

        this.cdr.markForCheck();
      },

      error: (err: unknown) => {

        this.canCreateUsers = false;
        this.users = [];
        this.expandedUserIds.clear();
        this.permissionsLoading = false;

        this.error = errorMessage(
          err,
          'Could not load user-management permissions.'
        );

        this.cdr.markForCheck();
      }

    });
  }

  // ------------------------------------------------------------
  // MAIN ADMIN: LOAD USERS
  // ------------------------------------------------------------

  loadUsers(): void {

    if (!this.canManageUsers || this.loading) {
      return;
    }

    this.loading = true;
    this.error = '';

    this.api.managedUsers().subscribe({
      next: users => {
        this.users = users as HierarchicalManagedUser[];
        this.loading = false;
        this.cdr.markForCheck();
      },
      error: err => {
        this.error = errorMessage(err, 'Could not load users.');
        this.loading = false;
        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // MAIN ADMIN: CREATE USER
  // ------------------------------------------------------------

  createUser(): void {

    if (
      !this.canManageUsers ||
      this.permissionsLoading ||
      this.saving
    ) {
      return;
    }

    this.error = '';
    this.success = '';

    if (
      !this.form.name.trim() ||
      !this.form.email.trim() ||
      !this.form.password
    ) {
      this.error = 'Please complete all fields.';
      return;
    }

    if (this.form.password.length < 8) {
      this.error = 'Password must contain at least 8 characters.';
      return;
    }

    this.saving = true;

    this.api.createManagedUser({
      name: this.form.name.trim(),
      email: this.form.email.trim(),
      password: this.form.password,
      role: this.form.role
    }).subscribe({
      next: user => {
        this.users = [
          ...this.users,
          user as HierarchicalManagedUser
        ];

        this.form = {
          name: '',
          email: '',
          password: '',
          role: 'VIEWER'
        };

        this.saving = false;
        this.success = 'User created successfully.';
        this.cdr.markForCheck();
      },
      error: err => {
        this.saving = false;
        this.error = errorMessage(err, 'Could not create user.');
        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // MAIN ADMIN: UPDATE USER ROLE
  // ------------------------------------------------------------

  updateRole(user: ManagedUser): void {

    if (!this.canManageUsers || this.updatingUserId !== null) {
      return;
    }

    this.error = '';
    this.success = '';

    const userId = user.id;
    const userName = user.name;
    const selectedRole = user.role;

    this.updatingUserId = userId;

    this.api.updateManagedUserRole(userId, selectedRole)
      .pipe(
        finalize(() => {
          this.updatingUserId = null;
          this.cdr.markForCheck();
        })
      )
      .subscribe({

        next: () => {

          this.success = `Role updated successfully for ${userName}.`;

          this.loadUsers();

          this.cdr.markForCheck();
        },

        error: err => {

          this.error = errorMessage(
            err,
            'Could not update user role.'
          );

          this.loadUsers();

          this.cdr.markForCheck();
        }

      });
  }

  // ------------------------------------------------------------
  // MAIN ADMIN: OPEN DELETE CONFIRMATION POPUP
  // ------------------------------------------------------------

  openDeleteConfirmation(user: ManagedUser): void {

    if (!this.canManageUsers || this.deletingUserId !== null) {
      return;
    }

    if (this.updatingUserId !== null) {
      return;
    }

    this.error = '';
    this.success = '';

    this.userToDelete = user;
    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // MAIN ADMIN: CANCEL DELETE
  // ------------------------------------------------------------

  cancelDelete(): void {

    if (this.deletingUserId !== null) {
      return;
    }

    this.userToDelete = null;
    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // MAIN ADMIN: CONFIRM DELETE
  // ------------------------------------------------------------

  confirmDelete(): void {

    if (
      !this.canManageUsers ||
      !this.userToDelete ||
      this.deletingUserId !== null
    ) {
      return;
    }

    const user = this.userToDelete;

    this.error = '';
    this.success = '';

    this.deletingUserId = user.id;

    this.api.deleteManagedUser(user.id).subscribe({
      next: () => {

        this.users = this.users.filter(
          item => item.id !== user.id
        );

        this.expandedUserIds.delete(user.id);

        this.deletingUserId = null;
        this.userToDelete = null;

        this.success = `User "${user.name}" deleted successfully.`;

        this.cdr.markForCheck();
      },
      error: err => {

        this.deletingUserId = null;

        this.error = errorMessage(
          err,
          'Could not delete user.'
        );

        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // ROLE LABELS
  // ------------------------------------------------------------

  roleLabel(role: UserRole): string {
    switch (role) {
      case 'ADMIN':
        return 'Administrator';

      case 'VIEWER':
        return 'Viewer';

      default:
        return role;
    }
  }

  // ------------------------------------------------------------
  // VIEWER: LOAD ELIGIBLE REQUESTS
  // ------------------------------------------------------------

  loadEligibleRequests(): void {

    if (!this.isViewer || this.loadingEligibleRequests) {
      return;
    }

    this.loadingEligibleRequests = true;
    this.error = '';

    this.http
      .get<EligibleViewerRequest[]>(
        '/api/request-approvals/eligible-requests'
      )
      .pipe(
        finalize(() => {
          this.loadingEligibleRequests = false;
          this.cdr.markForCheck();
        })
      )
      .subscribe({

        next: requests => {

          this.eligibleRequests = Array.isArray(requests)
            ? requests
            : [];

          this.cdr.markForCheck();
        },

        error: err => {

          this.error = errorMessage(
            err,
            'Could not load quotation requests waiting for your submission.'
          );

          this.cdr.markForCheck();
        }

      });
  }

  // ------------------------------------------------------------
  // VIEWER: SUBMIT REQUEST FOR ADMIN REVIEW
  // ------------------------------------------------------------

  submitForAdminReview(requestId: number): void {

    if (
      !this.isViewer ||
      this.submittingRequestId !== null ||
      !requestId
    ) {
      return;
    }

    const request = this.eligibleRequests.find(
      item => item.id === requestId
    );

    if (!request) {
      return;
    }

    this.error = '';
    this.success = '';

    this.submittingRequestId = requestId;

    this.http
      .post(
        `/api/request-approvals/requests/${requestId}/submit`,
        {}
      )
      .pipe(
        finalize(() => {
          this.submittingRequestId = null;
          this.cdr.markForCheck();
        })
      )
      .subscribe({

        next: () => {

          this.eligibleRequests = this.eligibleRequests.filter(
            item => item.id !== requestId
          );

          this.success =
            `Request #${requestId} has been submitted to Admin for recommendation.`;

          window.dispatchEvent(
            new Event('iqas-approval-updated')
          );

          this.cdr.markForCheck();
        },

        error: err => {

          this.error = errorMessage(
            err,
            'Could not submit this request for Admin review.'
          );

          this.cdr.markForCheck();
        }

      });
  }

  // ------------------------------------------------------------
  // ADMIN: LOAD APPROVAL NOTIFICATIONS
  // ------------------------------------------------------------

  loadPendingApprovals(): void {

    if (!this.canManageApprovals) {
      return;
    }

    this.loadingApprovals = true;

    this.api.pendingApprovals().subscribe({
      next: approvals => {
        this.pendingApprovals = approvals;
        this.loadingApprovals = false;

        this.cdr.markForCheck();

        if (this.scrollToPendingApprovals) {
          this.schedulePendingApprovalScroll();
        }
      },
      error: err => {
        this.error = errorMessage(
          err,
          'Could not load pending approval notifications.'
        );

        this.loadingApprovals = false;
        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // VIEW QUOTATION REQUEST
  // ------------------------------------------------------------

  openRequest(requestId: number): void {

    if (!this.canManageApprovals) {
      return;
    }

    this.router.navigate(
      ['/quotation-requests'],
      {
        queryParams: { id: requestId }
      }
    );
  }

  // ------------------------------------------------------------
  // OPEN ADMIN RECOMMENDATION CONFIRMATION POPUP
  // ------------------------------------------------------------

  openApprovalConfirmation(
    approval: RequestApprovalDto,
    decision: 'APPROVED' | 'REJECTED'
  ): void {

    if (!this.canManageApprovals) {
      return;
    }

    if (this.decidingApprovalId !== null) {
      return;
    }

    this.error = '';
    this.success = '';

    this.approvalToDecide = approval;
    this.approvalDecision = decision;

    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // CANCEL ADMIN RECOMMENDATION
  // ------------------------------------------------------------

  cancelApprovalConfirmation(): void {

    if (this.decidingApprovalId !== null) {
      return;
    }

    this.approvalToDecide = null;
    this.approvalDecision = null;

    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // CONFIRM ADMIN RECOMMENDATION
  // ------------------------------------------------------------

  confirmApprovalDecision(): void {

    if (
      !this.canManageApprovals ||
      !this.approvalToDecide ||
      !this.approvalDecision ||
      this.decidingApprovalId !== null
    ) {
      return;
    }

    const approval = this.approvalToDecide;
    const decision = this.approvalDecision;

    this.error = '';
    this.success = '';

    this.decidingApprovalId = approval.id;

    this.api.decideApproval(approval.id, decision).subscribe({
      next: () => {

        this.pendingApprovals = this.pendingApprovals.filter(
          item => item.id !== approval.id
        );

        this.decidingApprovalId = null;
        this.approvalToDecide = null;
        this.approvalDecision = null;

        this.success = decision === 'APPROVED'
          ? `Admin approval recommendation submitted for request #${approval.requestId}.`
          : `Admin rejection recommendation submitted for request #${approval.requestId}.`;

        window.dispatchEvent(
          new Event('iqas-approval-updated')
        );

        this.cdr.markForCheck();
      },
      error: err => {

        this.decidingApprovalId = null;

        this.error = errorMessage(
          err,
          'Could not update the Admin recommendation.'
        );

        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // ADMIN: OPEN DIRECT FINAL-DECISION CONFIRMATION
  // ------------------------------------------------------------

  openDirectApprovalConfirmation(
    approval: RequestApprovalDto,
    decision: 'APPROVED' | 'REJECTED'
  ): void {

    if (!this.isMainAdmin || this.decidingApprovalId !== null) {
      return;
    }

    this.error = '';
    this.success = '';

    this.directApprovalToDecide = approval;
    this.directApprovalDecision = decision;

    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // ADMIN: CANCEL DIRECT FINAL-DECISION CONFIRMATION
  // ------------------------------------------------------------

  cancelDirectApprovalConfirmation(): void {

    if (this.decidingApprovalId !== null) {
      return;
    }

    this.directApprovalToDecide = null;
    this.directApprovalDecision = null;

    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // ADMIN: CONFIRM DIRECT FINAL DECISION
  // ------------------------------------------------------------

  confirmDirectApprovalDecision(): void {

    if (
      !this.isMainAdmin ||
      !this.directApprovalToDecide ||
      !this.directApprovalDecision ||
      this.decidingApprovalId !== null
    ) {
      return;
    }

    const approval = this.directApprovalToDecide;
    const decision = this.directApprovalDecision;

    this.error = '';
    this.success = '';

    this.decidingApprovalId = approval.id;

    this.api.directDecideApproval(
      approval.id,
      decision,
      null
    ).subscribe({
      next: () => {

        this.pendingApprovals = this.pendingApprovals.filter(
          item => item.id !== approval.id
        );

        this.decidingApprovalId = null;
        this.directApprovalToDecide = null;
        this.directApprovalDecision = null;

        this.success = decision === 'APPROVED'
          ? `Request #${approval.requestId} was directly approved by Admin.`
          : `Request #${approval.requestId} was directly rejected by Admin.`;

        window.dispatchEvent(
          new Event('iqas-approval-updated')
        );

        this.cdr.markForCheck();
      },
      error: err => {

        this.decidingApprovalId = null;

        this.error = errorMessage(
          err,
          'Could not make the direct final decision.'
        );

        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // BACK BUTTON
  // ------------------------------------------------------------

  goBack(): void {
    this.location.back();
  }
}
