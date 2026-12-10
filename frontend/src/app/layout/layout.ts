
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
import { LoadingService } from '../core/loading.service';

import {
  RouterOutlet,
  RouterLink,
  RouterLinkActive,
  Router,
  NavigationEnd,
  NavigationStart,
  NavigationCancel,
  NavigationError
} from '@angular/router';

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

  readonly isLoading: LoadingService['isLoading'];

  get loggedInRole(): string {
    return currentRole()
      .toUpperCase()
      .replace('ROLE_', '');
  }

  isViewer(): boolean {
    return this.loggedInRole === 'VIEWER';
  }

  canSeeIncomingEmails(): boolean {
    return this.admin();
  }

  canSeeMissingInformation(): boolean {
    return this.admin();
  }

  canSeeMasterData(): boolean {
    return this.admin();
  }

  // Admin uses the main User Management page.
  canSeeUserManagement(): boolean {
    return this.admin();
  }

  // Viewer uses the separate Viewer User Management page.
  canSeeViewerUserManagement(): boolean {
    return this.isViewer();
  }

  canSeeReports(): boolean {
    return this.admin();
  }

  canSeeSettings(): boolean {
    return this.admin();
  }

  // Approval notifications are only for Admin.
  get canSeeApprovalNotifications(): boolean {
    return (
      this.isUserManagementPage &&
      this.admin()
    );
  }

  constructor(
    public router: Router,
    private location: Location,
    private api: ApiService,
    private loadingService: LoadingService
  ) {
    this.isLoading = this.loadingService.isLoading;
  }

  ngOnInit(): void {

    this.checkCurrentPage(this.router.url);

    this.router.events.subscribe(event => {

      if (event instanceof NavigationStart) {

        this.loadingService.startLoading();

      } else if (
        event instanceof NavigationEnd ||
        event instanceof NavigationCancel ||
        event instanceof NavigationError
      ) {

        this.loadingService.stopLoading();
      }

      if (event instanceof NavigationEnd) {

        this.checkCurrentPage(event.urlAfterRedirects);
      }
    });

    this.loadPendingApprovalCount();
  }

  private checkCurrentPage(url: string): void {

    const currentUrl = url.split('?')[0].split('#')[0];

    this.isUserManagementPage =
      currentUrl === '/user-management' ||
      currentUrl === '/viewer-user-management';
  }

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

  // Admin pending-approval notification navigation.
  openPendingApprovals(): void {

    if (!this.admin()) {
      return;
    }

    window.dispatchEvent(
      new Event('iqas-pending-approval-click')
    );

    this.router.navigate(['/user-management'], {
      queryParams: {
        section: 'pending-approvals'
      }
    });
  }

  @HostListener('window:iqas-approval-updated')
  refreshPendingApprovalCount(): void {
    this.loadPendingApprovalCount();
  }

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
