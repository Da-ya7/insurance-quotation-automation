
import { ChangeDetectorRef, Component, inject } from '@angular/core';
import { CommonModule, Location } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { HttpClient } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, forkJoin, of } from 'rxjs';

import {
  ApiService,
  RequestDetailDto,
  RequestDto,
  RequestSummary
} from '../core/api.service';
import {
  avatarColor,
  groupClass,
  groupLabel,
  initials,
  kindClass,
  kindLabel,
  money,
  shortDate,
  simpleStatusClass,
  statusLabel
} from '../core/format';

import { errorMessage } from '../core/http-error';
import { goBackOrHome } from '../core/nav';
import { startPolling } from '../core/polling';

@Component({
  selector: 'app-quotationrequest',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './quotationrequest.html',
  styleUrl: './quotationrequest.css'
})
export class Quotationrequest {

  private api = inject(ApiService);
  private http = inject(HttpClient);
  private cdr = inject(ChangeDetectorRef);
  private route = inject(ActivatedRoute);
  private router = inject(Router);
  private location = inject(Location);

  // Demo timing: reminder after 5 minutes; auto-close after 10 minutes.
  private readonly responseDeadlineMinutes = 10;
  private readonly reminderAfterMinutes = 5;

  readonly initials = initials;
  readonly avatarColor = avatarColor;
  readonly statusLabel = statusLabel;
  readonly groupClass = groupClass;
  readonly groupLabel = groupLabel;
  readonly kindClass = kindClass;
  readonly kindLabel = kindLabel;
  readonly statusClass = simpleStatusClass;
  readonly money = money;
  readonly shortDate = shortDate;

  readonly pageSize = 5;
  currentPage = 0;

  readonly groups = [
    { value: '', label: 'All groups' },
    { value: 'PROCESSING', label: 'Processing' },
    { value: 'MISSING_DETAILS', label: 'Missing Details' },
    { value: 'COMPLETED', label: 'Quotation Sent' },
    { value: 'NEEDS_ATTENTION', label: 'Needs Attention' }
  ];

  requests: RequestDto[] = [];
  summary: RequestSummary | null = null;

  statusOptions = new Map<string, string>();

  detail: RequestDetailDto | null = null;
  detailError = '';

  searchText = '';
  group = '';
  status = '';

  responseFilter = '';
  approvalFilter = '';

  selectedId: number | null = null;

  // Automatically scroll to the selected client's detail section.
  private shouldScrollToDetails = false;

  loading = true;
  errorMessage = '';
  lastUpdated: Date | null = null;

  // Internal approval action state
  approvalActionRequestId: number | null = null;
  approvalMessage = '';
  approvalError = '';

  // Shared centred confirmation popup
  showApprovalConfirm = false;
  pendingApprovalRequestId: number | null = null;
  pendingDecision: 'APPROVED' | 'REJECTED' | null = null;

  // Identifies a Viewer submission confirmation
  pendingViewerSubmission = false;

  get loggedInRole(): string {
    return currentRole().toUpperCase().replace('ROLE_', '');
  }

  get isViewer(): boolean {
    return this.loggedInRole === 'VIEWER';
  }

  get isApprover(): boolean {
    return this.loggedInRole === 'APPROVER'
      || this.loggedInRole === 'ADMIN';
  }

  private poller = startPolling(
    () => forkJoin({
      list: this.api.requests(this.status, this.group),

      summary: this.api.requestSummary(),

      detail: this.selectedId !== null
        ? this.api.request(this.selectedId).pipe(
            catchError(err => {
              this.detailError = errorMessage(
                err,
                'Could not load request details.'
              );

              return of(null);
            })
          )
        : of(null)
    }),

    ({ list, summary, detail }) => {

      this.requests = list;
      this.summary = summary;

      list.forEach(r => {
        this.statusOptions.set(r.status, r.statusLabel);
      });

      if (detail) {
        this.detail = detail;
        this.detailError = '';
      }

      this.adjustPage();

      this.loading = false;
      this.errorMessage = '';
      this.lastUpdated = new Date();

      // Scroll only after the selected client's details are loaded.
      if (
        this.shouldScrollToDetails &&
        this.selectedId !== null &&
        detail
      ) {
        this.shouldScrollToDetails = false;

        this.cdr.detectChanges();

        setTimeout(() => {
          document.getElementById('request-detail')
            ?.scrollIntoView({
              behavior: 'smooth',
              block: 'start'
            });
        }, 0);
      }

      this.cdr.markForCheck();
    },

    message => {
      this.errorMessage = message;
      this.loading = false;
      this.cdr.markForCheck();
    }
  );

  constructor() {

    this.route.queryParamMap
      .pipe(takeUntilDestroyed())
      .subscribe(params => {

        const g = params.get('group') ?? '';
        const s = params.get('status') ?? '';
        const response = params.get('response') ?? '';
        const approval = params.get('approval') ?? '';

        const idParam = params.get('id');

        const id =
          idParam && /^\d+$/.test(idParam)
            ? Number(idParam)
            : null;

        const changed =
          g !== this.group ||
          s !== this.status ||
          response !== this.responseFilter ||
          approval !== this.approvalFilter ||
          id !== this.selectedId;

        if (
          g !== this.group ||
          s !== this.status ||
          response !== this.responseFilter ||
          approval !== this.approvalFilter
        ) {
          this.currentPage = 0;
        }

        if (id !== this.selectedId) {
          this.detail = null;
          this.detailError = '';

          this.shouldScrollToDetails = id !== null;
        }

        this.group = g;
        this.status = s;
        this.responseFilter = response;
        this.approvalFilter = approval;
        this.selectedId = id;

        if (changed) {
          this.poller.refresh();
        }
      });
  }

  // =========================================================
  // CLIENT RESPONSE STATUS
  // This must represent the LATEST quotation for the request.
  // =========================================================

  getResponseStatus(request: RequestDto): string {

    const responseStatus =
      (request.responseStatus ?? '').trim().toUpperCase();

    // Client acceptance takes priority over closure.
    if (responseStatus === 'ACCEPTED') {
      return 'ACCEPTED';
    }

    if (responseStatus === 'REJECTED') {
      return 'REJECTED';
    }

    // A quotation closed without a client response.
    if (
      request.closedAt &&
      (request.closureReason ?? '').toUpperCase() === 'NO_RESPONSE'
    ) {
      return 'CLOSED';
    }

    const quotation = request as RequestDto & {
      quotationStatus?: string | null;
      quotationSentAt?: string | null;
      quotationPdfAvailable?: boolean;
    };

    const quotationStatus =
      (quotation.quotationStatus ?? '').trim().toUpperCase();

    const quotationWasSent =
      quotationStatus === 'SENT' &&
      !!quotation.quotationSentAt &&
      quotation.quotationPdfAvailable !== false;

    if (!quotationWasSent) {
      return 'NOT_SENT';
    }

    // Sent quotation, waiting for the client's response.
    return 'PENDING';
  }

  // =========================================================
  // TRACKING NEXT ACTION
  // =========================================================

  getTrackingNextAction(
    quotation: RequestDetailDto['quotations'][number]
  ): string {

    const outcome = this.getTrackingOutcome(quotation);

    if (outcome === 'ACCEPTED') {
      return 'Client accepted the quotation. No further reminders will be sent.';
    }

    if (outcome === 'REJECTED') {
      return 'Client rejected the quotation. No further reminders will be sent.';
    }

    if (outcome === 'CLOSED') {
      return 'Request automatically closed because the client did not respond.';
    }

    if (outcome === 'DEADLINE_REACHED') {
      return 'Response deadline reached. Waiting for backend automatic closure.';
    }

    const stage = this.getTrackingStageIndex(quotation);

    if (stage === 0) {
      return 'Wait for the client response. A reminder is scheduled after 5 minutes.';
    }

    if (stage === 1) {
      return 'Continue waiting for the client response.';
    }

    if (stage === 2) {
      return 'Reminder is due. The system will send it automatically if no response is received.';
    }

    return 'Final waiting period. Automatic closure is due 10 minutes after the quotation was sent.';
  }

  // =========================================================
  // ADMIN / APPROVER BUTTON VISIBILITY
  // =========================================================

  canDecideRequest(request: RequestDto): boolean {

    if (!this.isApprover) {
      return false;
    }

    // Internal approval actions are allowed only after the
    // client accepts the latest quotation.
    if (this.getResponseStatus(request) !== 'ACCEPTED') {
      return false;
    }

    // A pending Viewer submission can still be decided.
    // Final decisions cannot be changed.
    return !request.approvalStatus
      || request.approvalStatus === 'PENDING';
  }

  // =========================================================
  // CLIENT RESPONSE MESSAGE FOR ADMIN / APPROVER
  // =========================================================

  getApprovalWaitingMessage(request: RequestDto): string {

    switch (this.getResponseStatus(request)) {
      case 'NOT_SENT':
        return 'Quotation Not Sent';

      case 'PENDING':
        return 'Waiting for Client Response';

      case 'REJECTED':
        return 'Client Rejected';

      case 'CLOSED':
        return (request.closureReason ?? '').toUpperCase() === 'NO_RESPONSE'
          ? 'Closed – No Response'
          : 'Closed';

      case 'ACCEPTED':
        return '';

      default:
        return 'Waiting for Client Response';
    }
  }

  // =========================================================
  // VIEWER: OPEN CENTRED SUBMISSION CONFIRMATION
  // =========================================================

  requestApproval(requestId: number): void {

    if (!this.isViewer) {
      return;
    }

    if (this.approvalActionRequestId !== null) {
      return;
    }

    const request = this.requests.find(r => r.id === requestId);

    if (request?.approvalStatus) {
      this.approvalError =
        'An approval request has already been submitted or decided.';
      return;
    }

    this.pendingApprovalRequestId = requestId;
    this.pendingDecision = null;
    this.pendingViewerSubmission = true;
    this.showApprovalConfirm = true;

    this.approvalError = '';
    this.approvalMessage = '';

    this.cdr.markForCheck();
  }

  // =========================================================
  // ADMIN / APPROVER: APPROVE OR REJECT
  // =========================================================

  decideRequest(
    requestId: number,
    decision: 'APPROVED' | 'REJECTED'
  ): void {

    if (!this.isApprover) {
      return;
    }

    if (this.approvalActionRequestId !== null) {
      return;
    }

    const request = this.requests.find(r => r.id === requestId);

    if (!request) {
      this.approvalError = 'Request not found. Please refresh the page.';
      return;
    }

    // Frontend guard: client must accept the latest quotation first.
    if (this.getResponseStatus(request) !== 'ACCEPTED') {
      this.approvalError =
        'The client must accept the latest quotation before an internal approval decision.';
      return;
    }

    if (
      request.approvalStatus === 'APPROVED' ||
      request.approvalStatus === 'REJECTED'
    ) {
      this.approvalError =
        'This request already has a final approval decision.';
      return;
    }

    this.pendingApprovalRequestId = requestId;
    this.pendingDecision = decision;
    this.pendingViewerSubmission = false;
    this.showApprovalConfirm = true;

    this.approvalError = '';

    this.cdr.markForCheck();
  }

  // =========================================================
  // CANCEL CENTRED CONFIRMATION POPUP
  // =========================================================

  cancelApprovalDecision(): void {

    this.showApprovalConfirm = false;
    this.pendingApprovalRequestId = null;
    this.pendingDecision = null;
    this.pendingViewerSubmission = false;

    this.cdr.markForCheck();
  }

  // =========================================================
  // CONFIRM VIEWER SUBMISSION OR ADMIN / APPROVER DECISION
  // =========================================================

  confirmApprovalDecision(): void {

    const requestId = this.pendingApprovalRequestId;
    const decision = this.pendingDecision;
    const isViewerSubmission = this.pendingViewerSubmission;

    if (requestId === null) {
      return;
    }

    if (!isViewerSubmission && decision === null) {
      return;
    }

    this.showApprovalConfirm = false;
    this.pendingApprovalRequestId = null;
    this.pendingDecision = null;
    this.pendingViewerSubmission = false;

    if (isViewerSubmission) {
      this.executeViewerApprovalSubmission(requestId);
      return;
    }

    if (decision !== null) {
      this.executeDecision(requestId, decision);
    }
  }

  // =========================================================
  // VIEWER: ACTUALLY SUBMIT APPROVAL REQUEST
  // =========================================================

  private executeViewerApprovalSubmission(requestId: number): void {

    if (!this.isViewer) {
      return;
    }

    if (this.approvalActionRequestId !== null) {
      return;
    }

    this.approvalActionRequestId = requestId;
    this.approvalMessage = '';
    this.approvalError = '';

    this.http.post<{ approvalStatus: 'PENDING' }>(
      `/api/request-approvals/requests/${requestId}/submit`,
      {}
    ).subscribe({
      next: response => {

        this.requests = this.requests.map(r =>
          r.id === requestId
            ? {
                ...r,
                approvalStatus: response.approvalStatus || 'PENDING'
              }
            : r
        );

        this.approvalMessage =
          `Approval request submitted for Request #${requestId}.`;

        this.approvalActionRequestId = null;

        this.cdr.markForCheck();
        this.poller.refresh();
      },

      error: err => {
        this.approvalError = errorMessage(
          err,
          'Could not submit the approval request.'
        );

        this.approvalActionRequestId = null;
        this.cdr.markForCheck();
      }
    });
  }

  // =========================================================
  // ADMIN / APPROVER: EXECUTE APPROVAL OR REJECTION
  // =========================================================

  private executeDecision(
    requestId: number,
    decision: 'APPROVED' | 'REJECTED'
  ): void {

    if (!this.isApprover) {
      return;
    }

    if (this.approvalActionRequestId !== null) {
      return;
    }

    // Re-check before making the backend call. The client response
    // may have changed after the confirmation popup was opened.
    const request = this.requests.find(r => r.id === requestId);

    if (!request || this.getResponseStatus(request) !== 'ACCEPTED') {
      this.approvalError =
        'The client must accept the latest quotation before an internal approval decision. Please refresh the page.';
      this.cdr.markForCheck();
      return;
    }

    if (
      request.approvalStatus === 'APPROVED' ||
      request.approvalStatus === 'REJECTED'
    ) {
      this.approvalError =
        'This request already has a final approval decision.';
      this.cdr.markForCheck();
      return;
    }

    const action = decision === 'APPROVED' ? 'approve' : 'reject';

    this.approvalActionRequestId = requestId;
    this.approvalMessage = '';
    this.approvalError = '';

    this.http.post<{ approvalStatus: 'APPROVED' | 'REJECTED' }>(
      `/api/request-approvals/requests/${requestId}/decision`,
      {
        decision,
        comments: null
      }
    ).subscribe({
      next: response => {

        this.requests = this.requests.map(r =>
          r.id === requestId
            ? {
                ...r,
                approvalStatus: response.approvalStatus || decision
              }
            : r
        );

        this.approvalMessage =
          `Request #${requestId} has been ${action}d.`;

        this.approvalActionRequestId = null;

        this.cdr.markForCheck();
        this.poller.refresh();
      },

      error: err => {
        this.approvalError = errorMessage(
          err,
          `Could not ${action} this request.`
        );

        this.approvalActionRequestId = null;
        this.cdr.markForCheck();
      }
    });
  }

  // =========================================================
  // SUMMARY CARD COUNTS
  // =========================================================

  get acceptedCount(): number {
    return this.summary?.accepted ?? 0;
  }

  get rejectedCount(): number {
    return this.summary?.rejected ?? 0;
  }

  get pendingCount(): number {
    return this.summary?.pending ?? 0;
  }

  get closedCount(): number {
    return this.summary?.closed ?? 0;
  }

  get totalRequestCount(): number {
    return this.summary?.total ?? this.requests.length;
  }

  get userAcceptedCount(): number {
    return this.requests.filter(
      r => r.approvalStatus === 'APPROVED'
    ).length;
  }

  get userRejectedCount(): number {
    return this.requests.filter(
      r => r.approvalStatus === 'REJECTED'
    ).length;
  }

  get responseLabel(): string {

    switch (this.responseFilter) {
      case 'ACCEPTED': return 'Client Accepted';
      case 'REJECTED': return 'Client Rejected';
      case 'PENDING': return 'Pending';
      case 'CLOSED': return 'Closed';
      case 'NOT_SENT': return 'Not sent';
      default: return 'All responses';
    }
  }

  get approvalLabel(): string {
    switch (this.approvalFilter) {
      case 'APPROVED': return 'User Accepted';
      case 'REJECTED': return 'User Rejected';
      default: return '';
    }
  }

  // =========================================================
  // STATUS OPTIONS
  // =========================================================

  get statusList(): { value: string; label: string }[] {
    return [...this.statusOptions.entries()]
      .map(([value, label]) => ({ value, label }));
  }

  // =========================================================
  // FILTERED REQUESTS
  // =========================================================

  get filteredRequests(): RequestDto[] {

    const search = this.searchText.trim().toLowerCase();

    return this.requests.filter(r => {

      const matchesSearch =
        !search ||
        r.reference.toLowerCase().includes(search) ||
        (r.clientName ?? '').toLowerCase().includes(search) ||
        (r.clientCode ?? '').toLowerCase().includes(search) ||
        (r.destination ?? '').toLowerCase().includes(search) ||
        (r.insuranceType ?? '').toLowerCase().includes(search) ||
        (r.clientEmail ?? '').toLowerCase().includes(search);

      const matchesResponse =
        !this.responseFilter ||
        this.getResponseStatus(r) === this.responseFilter;

      const matchesApproval =
        !this.approvalFilter ||
        r.approvalStatus === this.approvalFilter;

      return matchesSearch && matchesResponse && matchesApproval;
    });
  }

  // =========================================================
  // PAGINATION
  // =========================================================

  get paginatedRequests(): RequestDto[] {

    const start = this.currentPage * this.pageSize;

    return this.filteredRequests.slice(
      start,
      start + this.pageSize
    );
  }

  get totalPages(): number {
    return Math.ceil(
      this.filteredRequests.length / this.pageSize
    );
  }

  get showingFrom(): number {
    return this.filteredRequests.length === 0
      ? 0
      : this.currentPage * this.pageSize + 1;
  }

  get showingTo(): number {
    return Math.min(
      (this.currentPage + 1) * this.pageSize,
      this.filteredRequests.length
    );
  }

  // =========================================================
  // DETAIL FIELD ENTRIES
  // =========================================================

  get fieldEntries(): { key: string; value: string }[] {
    return Object.entries(this.detail?.fields ?? {})
      .map(([key, value]) => ({ key, value }));
  }

  // =========================================================
  // SEARCH AND PAGINATION ACTIONS
  // =========================================================

  onSearchChange(): void {
    this.currentPage = 0;
  }

  previousPage(): void {
    if (this.currentPage > 0) {
      this.currentPage--;
    }
  }

  nextPage(): void {
    if (this.currentPage + 1 < this.totalPages) {
      this.currentPage++;
    }
  }

  private adjustPage(): void {

    const pages = this.totalPages;

    if (pages === 0) {
      this.currentPage = 0;
    } else if (this.currentPage >= pages) {
      this.currentPage = pages - 1;
    }
  }

  // =========================================================
  // URL NAVIGATION
  // =========================================================

  navigateQuery(
    params: Record<string, string | null>
  ): void {

    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge'
    });
  }

  applyFilters(): void {

    this.currentPage = 0;

    this.navigateQuery({
      group: this.group || null,
      status: this.status || null,
      response: null
    });
  }

  filterGroup(group: string): void {

    this.group = group;
    this.status = '';
    this.responseFilter = '';
    this.approvalFilter = '';

    this.currentPage = 0;

    this.navigateQuery({
      group: group || null,
      status: null,
      response: null,
      approval: null
    });
  }

  filterResponse(response: string): void {

    this.responseFilter = response;
    this.approvalFilter = '';
    this.group = '';
    this.status = '';

    this.currentPage = 0;

    this.navigateQuery({
      group: null,
      status: null,
      response: response || null,
      approval: null
    });
  }

  filterApproval(approval: string): void {

    this.approvalFilter = approval;
    this.responseFilter = '';
    this.group = '';
    this.status = '';

    this.currentPage = 0;

    this.navigateQuery({
      group: null,
      status: null,
      response: null,
      approval: approval || null
    });
  }

  select(r: RequestDto): void {
    this.navigateQuery({
      id: String(r.id)
    });
  }

  closeDetail(): void {
    this.navigateQuery({
      id: null
    });
  }

  // =========================================================
  // REFRESH AND CLEAR
  // =========================================================

  refresh(): void {
    this.loading = true;
    this.poller.refresh();
  }

  clearFilters(): void {

    this.searchText = '';
    this.currentPage = 0;

    this.navigateQuery({
      group: null,
      status: null,
      response: null,
      approval: null
    });
  }

  goBack(): void {
    goBackOrHome(this.location, this.router);
  }
}
