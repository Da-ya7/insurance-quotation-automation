
import {
  Component,
  HostListener,
  OnInit
} from '@angular/core';

import { CommonModule, Location } from '@angular/common';

import {
  clearSession,
  currentRole,
  currentUserName,
  isAdmin
} from '../core/auth';

import { ApiService } from '../core/api.service';

import {
  RouterOutlet,
  RouterLink,
  RouterLinkActive,
  Router,
  NavigationEnd
} from '@angular/router';

import { filter } from 'rxjs/operators';

@Component({
  selector: 'app-layout',
  standalone: true,
  imports: [
    CommonModule,
    RouterOutlet,
    RouterLink,
    RouterLinkActive
  ],
  templateUrl: './layout.html',
  styleUrl: './layout.css'
})
export class Layout implements OnInit {

  sidebarOpen = true;

  showLogoutConfirm = false;

  pendingApprovalCount = 0;

  isUserManagementPage = false;

  readonly userName = currentUserName;
  readonly role = currentRole;
  readonly admin = isAdmin;

  get loggedInRole(): string {
    return currentRole()
      .toUpperCase()
      .replace('ROLE_', '');
  }

  isApprover(): boolean {
    return this.loggedInRole === 'APPROVER';
  }

  isViewer(): boolean {
    return this.loggedInRole === 'VIEWER';
  }

  isOperations(): boolean {
    return this.loggedInRole === 'OPERATIONS';
  }

  canSeeIncomingEmails(): boolean {
    return this.admin() || this.isApprover() || this.isOperations();
  }

  canSeeMissingInformation(): boolean {
    return this.admin() || this.isApprover() || this.isOperations();
  }

  canSeeMasterData(): boolean {
    return this.admin();
  }

  canSeeUserManagement(): boolean {
    return this.admin() || this.isApprover();
  }

  canSeeReports(): boolean {
    return this.admin() || this.isApprover() || this.isOperations();
  }

  canSeeSettings(): boolean {
    return this.admin();
  }

  // Show notifications only on User Management page.
  get canSeeApprovalNotifications(): boolean {
    return (
      this.isUserManagementPage &&
      (this.admin() || this.isApprover())
    );
  }

  constructor(
    public router: Router,
    private location: Location,
    private api: ApiService
  ) {}

  ngOnInit(): void {

    // Check the current page.
    this.checkCurrentPage(this.router.url);

    // Update visibility whenever the page changes.
    this.router.events
      .pipe(
        filter(event => event instanceof NavigationEnd)
      )
      .subscribe((event) => {
        const navigation = event as NavigationEnd;
        this.checkCurrentPage(navigation.urlAfterRedirects);
      });

    this.loadPendingApprovalCount();
  }

  private checkCurrentPage(url: string): void {
    this.isUserManagementPage =
      url.split('?')[0].split('#')[0] === '/user-management';
  }

  // Load pending approval notification count.
  loadPendingApprovalCount(): void {

    if (!this.canSeeUserManagement()) {
      this.pendingApprovalCount = 0;
      return;
    }

    this.api.pendingApprovals().subscribe({
      next: (approvals) => {
        this.pendingApprovalCount = Array.isArray(approvals)
          ? approvals.length
          : 0;
      },
      error: (error) => {
        console.error(
          'Failed to load pending approval count:',
          error
        );

        this.pendingApprovalCount = 0;
      }
    });
  }

  // Navigate and trigger scrolling on every notification click.
  openPendingApprovals(): void {

    window.dispatchEvent(
      new Event('iqas-pending-approval-click')
    );

    this.router.navigate(['/user-management'], {
      queryParams: {
        section: 'pending-approvals'
      }
    });
  }

  // Refresh count after approval or rejection.
  @HostListener('window:iqas-approval-updated')
  refreshPendingApprovalCount(): void {
    this.loadPendingApprovalCount();
  }

  // Listen for logout requests from child pages.
  @HostListener('window:iqas-logout-request')
  openLogoutConfirmation(): void {
    this.showLogoutConfirm = true;
  }

  toggleSidebar(): void {
    this.sidebarOpen = !this.sidebarOpen;
  }

  goBack(): void {
    this.location.back();
  }

  logout(): void {
    this.showLogoutConfirm = true;
  }

  cancelLogout(): void {
    this.showLogoutConfirm = false;
  }

  confirmLogout(): void {
    this.showLogoutConfirm = false;

    clearSession();

    this.router.navigate(['/login']);
  }
}
