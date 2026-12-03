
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
import { finalize } from 'rxjs/operators';

import {
  ApiService,
  ManagedUser,
  UserRole,
  RequestApprovalDto
} from '../core/api.service';

import { currentRole } from '../core/auth';
import { errorMessage } from '../core/http-error';

@Component({
  selector: 'app-user-management',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './user-management.html',
  styleUrl: './user-management.css'
})
export class UserManagement implements OnInit, AfterViewInit, OnDestroy {

  private api = inject(ApiService);
  private cdr = inject(ChangeDetectorRef);
  private location = inject(Location);
  private router = inject(Router);
  private route = inject(ActivatedRoute);

  private scrollToPendingApprovals = false;
  private scrollRetryCount = 0;
  private scrollTimer: ReturnType<typeof setTimeout> | null = null;

  private approvalNotificationClickHandler = () => {
    this.scrollToPendingApprovals = true;
    this.scrollRetryCount = 0;
    this.schedulePendingApprovalScroll();
  };

  users: ManagedUser[] = [];
  pendingApprovals: RequestApprovalDto[] = [];

  loading = false;
  loadingApprovals = false;
  saving = false;

  updatingUserId: number | null = null;
  deletingUserId: number | null = null;
  decidingApprovalId: number | null = null;

  // Delete confirmation popup
  userToDelete: ManagedUser | null = null;

  // Approval confirmation popup
  approvalToDecide: RequestApprovalDto | null = null;
  approvalDecision: 'APPROVED' | 'REJECTED' | null = null;

  error = '';
  success = '';

  get pendingApprovalCount(): number {
    return this.pendingApprovals.length;
  }

  readonly roles: UserRole[] = [
    'ADMIN',
    'OPERATIONS',
    'APPROVER',
    'VIEWER'
  ];

  form = {
    name: '',
    email: '',
    password: '',
    role: 'OPERATIONS' as UserRole
  };

  // ------------------------------------------------------------
  // ROLE CHECKS

  get isAdmin(): boolean {
    return currentRole().toUpperCase().replace('ROLE_', '') === 'ADMIN';
  }

  get isApprover(): boolean {
    return currentRole().toUpperCase().replace('ROLE_', '') === 'APPROVER';
  }

  get canManageApprovals(): boolean {
    return this.isAdmin || this.isApprover;
  }

  // ------------------------------------------------------------
  // INITIAL LOAD

  ngOnInit(): void {

    window.addEventListener(
      'iqas-pending-approval-click',
      this.approvalNotificationClickHandler
    );

    this.route.queryParamMap.subscribe(params => {

      this.scrollToPendingApprovals =
        params.get('section') === 'pending-approvals';

      if (this.scrollToPendingApprovals) {
        this.scrollRetryCount = 0;
        this.schedulePendingApprovalScroll();
      }

    });

    if (this.isAdmin) {
      this.loadUsers();
    }

    if (this.canManageApprovals) {
      this.loadPendingApprovals();
    }

    if (!this.isAdmin && !this.isApprover) {
      this.error = 'You do not have permission to access this page.';
    }
  }

  // ------------------------------------------------------------
  // CLEANUP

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

  ngAfterViewInit(): void {
    if (this.scrollToPendingApprovals) {
      this.schedulePendingApprovalScroll();
    }
  }

  private schedulePendingApprovalScroll(): void {

    if (!this.scrollToPendingApprovals) {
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

    if (!this.scrollToPendingApprovals) {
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
  // ADMIN: LOAD USERS

  loadUsers(): void {
    if (!this.isAdmin) {
      return;
    }

    this.loading = true;
    this.error = '';

    this.api.managedUsers().subscribe({
      next: users => {
        this.users = users;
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
  // ADMIN: CREATE USER

  createUser(): void {
    if (!this.isAdmin) {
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
        this.users = [...this.users, user];

        this.form = {
          name: '',
          email: '',
          password: '',
          role: 'OPERATIONS'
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
  // ADMIN: UPDATE USER ROLE

  updateRole(user: ManagedUser): void {

    if (!this.isAdmin || this.updatingUserId !== null) {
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

          // Get the latest saved users from the backend
          this.loadUsers();

          this.cdr.markForCheck();
        },

        error: err => {

          this.error = errorMessage(
            err,
            'Could not update user role.'
          );

          // Restore the actual values from the backend
          this.loadUsers();

          this.cdr.markForCheck();
        }

      });
  }

  // ------------------------------------------------------------
  // ADMIN: OPEN DELETE CONFIRMATION POPUP

  openDeleteConfirmation(user: ManagedUser): void {

    if (!this.isAdmin || this.deletingUserId !== null) {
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
  // ADMIN: CANCEL DELETE

  cancelDelete(): void {

    if (this.deletingUserId !== null) {
      return;
    }

    this.userToDelete = null;
    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // ADMIN: CONFIRM DELETE

  confirmDelete(): void {

    if (
      !this.isAdmin ||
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

  roleLabel(role: UserRole): string {
    switch (role) {
      case 'ADMIN':
        return 'Administrator';

      case 'OPERATIONS':
        return 'Operations';

      case 'APPROVER':
        return 'Approver';

      case 'VIEWER':
        return 'Viewer';

      default:
        return role;
    }
  }

  // ------------------------------------------------------------
  // ADMIN AND APPROVER: LOAD APPROVAL NOTIFICATIONS

  loadPendingApprovals(): void {
    if (!this.canManageApprovals) {
      return;
    }

    this.loadingApprovals = true;
    this.error = '';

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
  // OPEN APPROVE / REJECT CONFIRMATION POPUP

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
  // CANCEL APPROVE / REJECT

  cancelApprovalConfirmation(): void {

    if (this.decidingApprovalId !== null) {
      return;
    }

    this.approvalToDecide = null;
    this.approvalDecision = null;

    this.cdr.markForCheck();
  }

  // ------------------------------------------------------------
  // CONFIRM APPROVE / REJECT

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
          ? `Request #${approval.requestId} approved successfully.`
          : `Request #${approval.requestId} rejected successfully.`;

        window.dispatchEvent(new Event('iqas-approval-updated'));

        this.cdr.markForCheck();
      },
      error: err => {

        this.decidingApprovalId = null;

        this.error = errorMessage(
          err,
          'Could not update the approval decision.'
        );

        this.cdr.markForCheck();
      }
    });
  }

  // ------------------------------------------------------------
  // BACK BUTTON

  goBack(): void {
    this.location.back();
  }
}
