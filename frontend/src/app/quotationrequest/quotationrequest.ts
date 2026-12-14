
import { ChangeDetectorRef, Component, inject } from '@angular/core';
import { CommonModule, Location } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { HttpClient, HttpContext } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, forkJoin, of } from 'rxjs';

import {
  ApiService,
  RequestDetailDto,
  RequestDto,
  RequestSummary
} from '../core/api.service';

import { currentRole } from '../core/auth';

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
import { SKIP_GLOBAL_LOADING } from '../core/loading.service';

import { ClientAvatarComponent } from '../shared/client-avatar/client-avatar.component';

interface ApprovalWorkflowDto {
  id: number;
  requestId: number;
  clientName?: string;

  requestedBy?: string;
  requestedByEmail?: string;

  assignedAdmin?: string | null;
  assignedAdminEmail?: string | null;

  assignedViewer?: string | null;
  assignedViewerEmail?: string | null;

  approvalStatus: string;

  adminRecommendation?: 'APPROVED' | 'REJECTED' | null;
  adminRecommendationComments?: string | null;
  adminRecommendedAt?: string | null;

  requestedAt?: string | null;
  decidedAt?: string | null;
  comments?: string | null;

  decidedBy?: string | null;
  decidedByRole?: string | null;
}

@Component({
  selector: 'app-quotationrequest',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    ClientAvatarComponent
  ],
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
  allRequests: RequestDto[] = [];

  summary: RequestSummary | null = null;

  globalPendingApprovalCount = 0;

  approvals: ApprovalWorkflowDto[] = [];
  workflowApprovals: ApprovalWorkflowDto[] = [];

  workflowApprovalsLoaded = false;

  statusOptions = new Map<string, string>();

  detail: RequestDetailDto | null = null;
  detailError = '';
  detailLoading = false;

  private detailLoadSequence = 0;

  searchText = '';
  group = '';
  status = '';

  // SEARCH AUTOCOMPLETE
  showSearchSuggestions = false;

  responseFilter = '';
  approvalFilter = '';

  selectedId: number | null = null;

  private shouldScrollToDetails = false;

  loading = true;
  errorMessage = '';
  lastUpdated: Date | null = null;

  approvalActionRequestId: number | null = null;
  approvalMessage = '';
  approvalError = '';

  showApprovalConfirm = false;
  pendingApprovalRequestId: number | null = null;
  pendingDecision: 'APPROVED' | 'REJECTED' | null = null;

  // =========================================================
  // USER ROLE
  // =========================================================

  get loggedInRole(): string {
    return currentRole().toUpperCase().replace('ROLE_', '');
  }

  get isAdmin(): boolean {
    return this.loggedInRole === 'ADMIN';
  }

  get isViewer(): boolean {
    return this.loggedInRole === 'VIEWER';
  }

  // =========================================================
  // SEARCH AUTOCOMPLETE SUGGESTIONS
  // =========================================================

  get searchSuggestions(): string[] {
    const query = this.searchText.trim().toLowerCase();

    if (!query) {
      return [];
    }

    const values = this.requests.flatMap(request => [
      request.reference ?? '',
      request.clientName ?? '',
      request.clientCode ?? '',
      request.destination ?? '',
      request.insuranceType ?? '',
      request.clientEmail ?? ''
    ]);

    return [...new Set(
      values
        .filter(value =>
          value.toLowerCase().startsWith(query)
        )
    )].slice(0, 10);
  }

  onSearchInput(): void {
    this.currentPage = 0;
    this.showSearchSuggestions = true;
  }

  selectSearchSuggestion(value: string): void {
    this.searchText = value;
    this.showSearchSuggestions = false;
    this.currentPage = 0;
  }

  hideSearchSuggestions(): void {
    this.showSearchSuggestions = false;
  }

  clearSearch(): void {
    this.searchText = '';
    this.showSearchSuggestions = false;
    this.currentPage = 0;
  }

  // =========================================================
  // APPROVAL RECORD HELPERS
  // =========================================================

  getApprovalForRequest(requestId: number): ApprovalWorkflowDto | undefined {
    return this.approvals.find(
      approval => Number(approval.requestId) === Number(requestId)
    );
  }

  getWorkflowApprovalForRequest(requestId: number): ApprovalWorkflowDto | undefined {
    return this.workflowApprovals.find(
      approval => Number(approval.requestId) === Number(requestId)
    );
  }

  hasAssignedViewer(request: RequestDto | null | undefined): boolean {
    if (!request) {
      return false;
    }

    const assignedToId = (
      request as RequestDto & {
        assignedToId?: number | null;
      }
    ).assignedToId;

    return (
      assignedToId !== null &&
      assignedToId !== undefined &&
      Number(assignedToId) > 0
    );
  }

  getAdminRecommendationLabel(approval: ApprovalWorkflowDto): string {
    if (approval.adminRecommendation === 'APPROVED') {
      return 'Admin recommends approval';
    }

    if (approval.adminRecommendation === 'REJECTED') {
      return 'Admin recommends rejection';
    }

    return 'Waiting for Admin recommendation';
  }

  // =========================================================
  // INTERNAL WORKFLOW STATUS DISPLAY
  // =========================================================

  getWorkflowStatusLabel(request: RequestDto): string {
    const approval = this.getWorkflowApprovalForRequest(request.id);

    if (approval) {
      const approvalStatus =
        (approval.approvalStatus ?? '').trim().toUpperCase();

      if (approvalStatus === 'APPROVED') {
        return this.getFinalDecisionLabel(approval, 'APPROVED');
      }

      if (approvalStatus === 'REJECTED') {
        return this.getFinalDecisionLabel(approval, 'REJECTED');
      }

      if (approval.adminRecommendation) {
        const recommendation =
          approval.adminRecommendation.toUpperCase();

        return recommendation === 'APPROVED'
          ? '◗ ADMIN RECOMMENDED APPROVAL · WAITING FOR VIEWER FINAL APPROVAL'
          : '◗ ADMIN RECOMMENDED REJECTION · WAITING FOR VIEWER FINAL APPROVAL';
      }

      if (approvalStatus === 'PENDING') {
        return '◗ WAITING FOR ADMIN REVIEW';
      }

      return '';
    }

    const requestApprovalStatus =
      this.getInternalApprovalStatus(request);

    if (requestApprovalStatus === 'APPROVED') {
      return '✓ ACCEPTED';
    }

    if (requestApprovalStatus === 'REJECTED') {
      return '✕ REJECTED';
    }

    if (requestApprovalStatus === 'PENDING') {
      return '◗ WAITING FOR ADMIN REVIEW';
    }

    if (!this.workflowApprovalsLoaded) {
      return '';
    }

    if (
      this.hasClientAccepted(request) &&
      this.hasAssignedViewer(request)
    ) {
      return '◗ WAITING FOR VIEWER';
    }

    return '';
  }

  private getFinalDecisionLabel(
    approval: ApprovalWorkflowDto,
    decision: 'APPROVED' | 'REJECTED'
  ): string {
    const role =
      (approval.decidedByRole ?? '').trim().toUpperCase();

    const name =
      (approval.decidedBy ?? '').trim();

    const isApproved = decision === 'APPROVED';
    const symbol = isApproved ? '✓' : '✕';
    const decisionText = isApproved ? 'ACCEPTED' : 'REJECTED';

    let decisionMaker = '';

    if (role === 'ADMIN') {
      if (!name || name.toUpperCase() === 'ADMIN') {
        decisionMaker = 'ADMIN';
      } else {
        decisionMaker = `ADMIN ${name.toUpperCase()}`;
      }
    } else if (role === 'VIEWER') {
      if (!name) {
        decisionMaker = 'USER';
      } else if (name.toUpperCase().startsWith('USER ')) {
        decisionMaker = name.toUpperCase();
      } else {
        decisionMaker = `USER ${name.toUpperCase()}`;
      }
    } else {
      decisionMaker = name
        ? name.toUpperCase()
        : 'USER';
    }

    return `${symbol} ${decisionMaker} ${decisionText}`;
  }

  getWorkflowStatusClass(request: RequestDto): string {
    const approval = this.getWorkflowApprovalForRequest(request.id);

    if (approval) {
      const status =
        (approval.approvalStatus ?? '').trim().toUpperCase();

      if (status === 'APPROVED') {
        return 'approval-approved';
      }

      if (status === 'REJECTED') {
        return 'approval-rejected';
      }

      return 'approval-pending';
    }

    const requestStatus =
      this.getInternalApprovalStatus(request);

    if (requestStatus === 'APPROVED') {
      return 'approval-approved';
    }

    if (requestStatus === 'REJECTED') {
      return 'approval-rejected';
    }

    return 'approval-pending';
  }

  // =========================================================
  // LOAD APPROVALS FOR CURRENT USER
  // =========================================================

  private getApprovalsForCurrentUser(context?: HttpContext) {
    const options = context ? { context } : {};

    if (this.isAdmin) {
      return this.http.get<ApprovalWorkflowDto[]>(
        '/api/request-approvals/pending',
        options
      );
    }

    if (this.isViewer) {
      return this.http.get<ApprovalWorkflowDto[]>(
        '/api/request-approvals/my-approvals',
        options
      );
    }

    return of([] as ApprovalWorkflowDto[]);
  }

  // =========================================================
  // AUTOMATIC POLLING
  // =========================================================

  private poller = startPolling(
    (background) => {
      const context = new HttpContext().set(
        SKIP_GLOBAL_LOADING,
        background
      );

      return forkJoin({
        list: this.api.requests(
          this.status,
          this.group,
          context
        ),

        allRequests: this.api.requests(
          undefined,
          undefined,
          context
        ),

        summary: this.api.requestSummary(context),

        approvals: this.getApprovalsForCurrentUser(context),

        workflowApprovals: this.http.get<ApprovalWorkflowDto[]>(
          '/api/request-approvals/all-workflows',
          { context }
        ).pipe(
          catchError(() => of(null))
        ),

        pendingCount: this.http.get<number>(
          '/api/request-approvals/pending-count',
          { context }
        )
      });
    },

    ({
      list,
      allRequests,
      summary,
      approvals,
      workflowApprovals,
      pendingCount
    }) => {
      this.requests = list;
      this.allRequests = allRequests;
      this.summary = summary;

      this.approvals = approvals ?? [];

      this.workflowApprovalsLoaded =
        workflowApprovals !== null;

      this.workflowApprovals =
        workflowApprovals ?? [];

      this.globalPendingApprovalCount =
        Number(pendingCount) || 0;

      list.forEach(r => {
        this.statusOptions.set(r.status, r.statusLabel);
      });

      this.adjustPage();

      this.loading = false;
      this.errorMessage = '';
      this.lastUpdated = new Date();

      this.cdr.markForCheck();
    },

    message => {
      this.errorMessage = message;
      this.loading = false;
      this.cdr.markForCheck();
    }
  );

  // =========================================================
  // LOAD REQUEST DETAILS INDEPENDENTLY
  // =========================================================

  private loadRequestDetail(requestId: number): void {
    const sequence = ++this.detailLoadSequence;

    this.detail = null;
    this.detailError = '';
    this.detailLoading = true;

    this.cdr.markForCheck();

    this.api.request(requestId).subscribe({
      next: response => {
        if (
          sequence !== this.detailLoadSequence ||
          this.selectedId !== requestId
        ) {
          return;
        }

        this.detail = response;
        this.detailError = '';
        this.detailLoading = false;

        this.cdr.detectChanges();

        if (this.shouldScrollToDetails) {
          this.shouldScrollToDetails = false;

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

      error: err => {
        if (
          sequence !== this.detailLoadSequence ||
          this.selectedId !== requestId
        ) {
          return;
        }

        this.detail = null;
        this.detailError = errorMessage(
          err,
          'Could not load request details.'
        );
        this.detailLoading = false;

        this.shouldScrollToDetails = false;

        this.cdr.markForCheck();
      }
    });
  }

  // =========================================================
  // QUERY PARAMETER SUBSCRIPTION
  // =========================================================

  constructor() {
    this.route.queryParamMap
      .pipe(takeUntilDestroyed())
      .subscribe(params => {
        const g = params.get('group') ?? '';
        const s = params.get('status') ?? '';
        const response = params.get('response') ?? '';
        const approval =
          (params.get('approval') ?? '').toUpperCase();

        const idParam = params.get('id');

        const id =
          idParam && /^\d+$/.test(idParam)
            ? Number(idParam)
            : null;

        const filtersChanged =
          g !== this.group ||
          s !== this.status ||
          response !== this.responseFilter ||
          approval !== this.approvalFilter;

        const idChanged = id !== this.selectedId;

        if (filtersChanged) {
          this.currentPage = 0;
        }

        this.group = g;
        this.status = s;
        this.responseFilter = response;
        this.approvalFilter = approval;

        if (idChanged) {
          this.selectedId = id;

          if (id !== null) {
            this.shouldScrollToDetails = true;
            this.loadRequestDetail(id);
          } else {
            this.detailLoadSequence++;

            this.detail = null;
            this.detailError = '';
            this.detailLoading = false;
            this.shouldScrollToDetails = false;

            this.cdr.markForCheck();
          }
        }

        if (filtersChanged) {
          this.poller.refresh();
        }
      });
  }

  // =========================================================
  // CLIENT RESPONSE STATUS
  // =========================================================

  getResponseStatus(request: RequestDto): string {
    const responseStatus =
      (request.responseStatus ?? '').trim().toUpperCase();

    if (
      responseStatus === 'ACCEPTED' ||
      responseStatus === 'ACCEPTED_BEFORE_DEADLINE'
    ) {
      return 'ACCEPTED';
    }

    if (responseStatus === 'REJECTED') {
      return 'REJECTED';
    }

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

    return 'PENDING';
  }

  hasClientResponded(request: RequestDto): boolean {
    const responseStatus = this.getResponseStatus(request);

    return responseStatus === 'ACCEPTED'
      || responseStatus === 'REJECTED';
  }

  hasClientAccepted(request: RequestDto): boolean {
    return this.getResponseStatus(request) === 'ACCEPTED';
  }

  getInternalApprovalStatus(request: RequestDto): string {
    return (request.approvalStatus ?? '').trim().toUpperCase();
  }

  isInternallyApproved(request: RequestDto): boolean {
    return this.getInternalApprovalStatus(request) === 'APPROVED';
  }

  isInternallyRejected(request: RequestDto): boolean {
    return this.getInternalApprovalStatus(request) === 'REJECTED';
  }

  isInternalApprovalPending(request: RequestDto): boolean {
    return this.getInternalApprovalStatus(request) === 'PENDING';
  }

  // =========================================================
  // RESPONSE DISPLAY STATUS
  // =========================================================

  getResponseDisplayStatus(request: RequestDto): string {
    const status = this.getResponseStatus(request);

    if (status !== 'ACCEPTED') {
      return status;
    }

    const sentAt = this.getRequestSentAt(request);
    const responseAt = request.responseAt;

    if (!sentAt || !responseAt) {
      return 'ACCEPTED';
    }

    const sentTime = new Date(sentAt).getTime();
    const responseTime = new Date(responseAt).getTime();

    if (
      !Number.isFinite(sentTime) ||
      !Number.isFinite(responseTime)
    ) {
      return 'ACCEPTED';
    }

    const deadlineTime =
      sentTime + this.responseDeadlineMinutes * 60 * 1000;

    return responseTime <= deadlineTime
      ? 'ACCEPTED_BEFORE_DEADLINE'
      : 'ACCEPTED';
  }

  getResponseDisplayLabel(request: RequestDto): string {
    const status = this.getResponseDisplayStatus(request);

    switch (status) {
      case 'ACCEPTED_BEFORE_DEADLINE':
        return 'Accepted Before Deadline';
      case 'ACCEPTED':
        return 'Accepted';
      case 'REJECTED':
        return 'Rejected';
      case 'CLOSED':
        return 'Closed - No Response';
      case 'NOT_SENT':
        return 'Not sent';
      default:
        return 'Pending';
    }
  }

  // =========================================================
  // ADMIN BUTTON VISIBILITY
  // =========================================================

  canDecideRequest(request: RequestDto): boolean {
    if (
      !this.isAdmin ||
      !this.hasClientAccepted(request)
    ) {
      return false;
    }

    const approval = this.getApprovalForRequest(request.id);

    return !!approval
      && approval.approvalStatus?.trim().toUpperCase() === 'PENDING'
      && !approval.adminRecommendation;
  }

  // =========================================================
  // CLIENT RESPONSE MESSAGE FOR ADMIN
  // =========================================================

  getApprovalWaitingMessage(request: RequestDto): string {
    switch (this.getResponseStatus(request)) {
      case 'NOT_SENT':
        return 'Quotation Not Sent';
      case 'PENDING':
        return 'Waiting for Client Response';
      case 'REJECTED':
        return 'Client Rejected - Internal Approval Not Allowed';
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
  // ADMIN: OPEN RECOMMENDATION CONFIRMATION
  // =========================================================

  decideRequest(
    requestId: number,
    decision: 'APPROVED' | 'REJECTED'
  ): void {
    if (!this.isAdmin) {
      return;
    }

    if (this.approvalActionRequestId !== null) {
      return;
    }

    const request = this.requests.find(r => r.id === requestId);

    if (!request) {
      this.approvalError =
        'Request not found. Please refresh the page.';
      return;
    }

    if (!this.hasClientAccepted(request)) {
      this.approvalError =
        'The client must accept the quotation before an internal approval recommendation.';
      return;
    }

    if (!this.canDecideRequest(request)) {
      this.approvalError =
        'This approval is not assigned to your Admin account or has already been reviewed.';
      return;
    }

    this.pendingApprovalRequestId = requestId;
    this.pendingDecision = decision;
    this.showApprovalConfirm = true;

    this.approvalError = '';
    this.approvalMessage = '';

    this.cdr.markForCheck();
  }

  // =========================================================
  // CANCEL ADMIN CONFIRMATION POPUP
  // =========================================================

  cancelApprovalDecision(): void {
    this.showApprovalConfirm = false;
    this.pendingApprovalRequestId = null;
    this.pendingDecision = null;

    this.cdr.markForCheck();
  }

  // =========================================================
  // CONFIRM ADMIN RECOMMENDATION
  // =========================================================

  confirmApprovalDecision(): void {
    const requestId = this.pendingApprovalRequestId;
    const decision = this.pendingDecision;

    if (requestId === null || decision === null) {
      return;
    }

    this.showApprovalConfirm = false;
    this.pendingApprovalRequestId = null;
    this.pendingDecision = null;

    this.executeDecision(requestId, decision);
  }

  // =========================================================
  // ADMIN: SUBMIT RECOMMENDATION
  // =========================================================

  private executeDecision(
    requestId: number,
    decision: 'APPROVED' | 'REJECTED'
  ): void {
    if (
      !this.isAdmin ||
      this.approvalActionRequestId !== null
    ) {
      return;
    }

    const request = this.requests.find(r => r.id === requestId);
    const approval = this.getApprovalForRequest(requestId);

    if (
      !request ||
      !approval ||
      !this.hasClientAccepted(request) ||
      !this.canDecideRequest(request)
    ) {
      this.approvalError =
        'This approval is not assigned to you or is no longer available.';
      this.cdr.markForCheck();
      return;
    }

    this.approvalActionRequestId = requestId;
    this.approvalMessage = '';
    this.approvalError = '';

    this.http.put<ApprovalWorkflowDto>(
      `/api/request-approvals/${approval.id}/decision`,
      {
        decision,
        comments: null
      }
    ).subscribe({
      next: response => {
        this.approvals = this.approvals.map(a =>
          a.id === approval.id ? response : a
        );

        this.workflowApprovals = this.workflowApprovals.map(a =>
          a.id === approval.id ? response : a
        );

        this.approvalMessage =
          `Your recommendation for Request #${requestId} has been sent to the assigned Viewer.`;

        this.approvalActionRequestId = null;

        this.cdr.markForCheck();

        this.poller.refresh();
      },

      error: err => {
        this.approvalError = errorMessage(
          err,
          'Could not submit the Admin recommendation.'
        );

        this.approvalActionRequestId = null;
        this.cdr.markForCheck();
      }
    });
  }

  // =========================================================
  // SENT DATE AND TIME
  // =========================================================

  getRequestSentAt(request: RequestDto): string | null {
    const quotation = request as RequestDto & {
      quotationSentAt?: string | null;
    };

    return quotation.quotationSentAt ?? null;
  }

  // =========================================================
  // RESPONSE AND CLOSURE DATE/TIME
  // =========================================================

  getRequestEndAt(request: RequestDto): string | null {
    if (request.responseAt) {
      return request.responseAt;
    }

    if (request.closedAt) {
      return request.closedAt;
    }

    return null;
  }

  // =========================================================
  // DURATION FORMAT
  // =========================================================

  formatDuration(
    startAt: string | null,
    endAt: string | Date | null = null
  ): string {
    if (!startAt) {
      return '-';
    }

    const start = new Date(startAt).getTime();

    const end = endAt
      ? new Date(endAt).getTime()
      : Date.now();

    if (
      !Number.isFinite(start) ||
      !Number.isFinite(end) ||
      end < start
    ) {
      return '-';
    }

    const totalMinutes = Math.floor(
      (end - start) / (1000 * 60)
    );

    const days = Math.floor(totalMinutes / (24 * 60));

    const remainingHours = Math.floor(
      (totalMinutes % (24 * 60)) / 60
    );

    const remainingMinutes = totalMinutes % 60;

    if (days > 0) {
      return `${days}d ${remainingHours}h`;
    }

    if (remainingHours > 0) {
      return `${remainingHours}h ${remainingMinutes}m`;
    }

    return `${remainingMinutes}m`;
  }

  // =========================================================
  // REQUEST TAT
  // =========================================================

  getRequestTat(request: RequestDto): string {
    const sentAt = this.getRequestSentAt(request);

    if (!sentAt) {
      return '-';
    }

    return this.formatDuration(
      sentAt,
      this.getRequestEndAt(request)
    );
  }

  // =========================================================
  // QUOTATION HISTORY TAT
  // =========================================================

  getQuotationTat(quotation: {
    sentAt: string | null;
    responseAt: string | null;
    closedAt: string | null;
  }): string {
    if (!quotation.sentAt) {
      return '-';
    }

    const endAt =
      quotation.responseAt ||
      quotation.closedAt ||
      null;

    return this.formatDuration(
      quotation.sentAt,
      endAt
    );
  }

  // =========================================================
  // QUOTATION TRACKING TIMELINE
  // =========================================================

  getTrackingQuotation(
    detail: RequestDetailDto
  ): RequestDetailDto['quotations'][number] | null {
    const quotations = detail?.quotations ?? [];

    const sentQuotations = quotations
      .filter(q => !!q.sentAt)
      .sort((a, b) => {
        if (b.versionNo !== a.versionNo) {
          return b.versionNo - a.versionNo;
        }

        return new Date(b.sentAt!).getTime() -
          new Date(a.sentAt!).getTime();
      });

    return sentQuotations[0] ?? null;
  }

  getTrackingReminderDueAt(
    quotation: RequestDetailDto['quotations'][number]
  ): Date | null {
    if (!quotation.sentAt) {
      return null;
    }

    const sentTime = new Date(quotation.sentAt).getTime();

    if (!Number.isFinite(sentTime)) {
      return null;
    }

    return new Date(
      sentTime + this.reminderAfterMinutes * 60 * 1000
    );
  }

  getTrackingDeadlineAt(
    quotation: RequestDetailDto['quotations'][number]
  ): Date | null {
    if (!quotation.sentAt) {
      return null;
    }

    const sentTime = new Date(quotation.sentAt).getTime();

    if (!Number.isFinite(sentTime)) {
      return null;
    }

    return new Date(
      sentTime + this.responseDeadlineMinutes * 60 * 1000
    );
  }

  // =========================================================
  // CHECK WHETHER REMINDER WAS SENT BEFORE CLIENT RESPONSE
  // =========================================================

  wasReminderSentBeforeResponse(
    quotation: RequestDetailDto['quotations'][number]
  ): boolean {
    if (!quotation.reminderSentAt) {
      return false;
    }

    const reminderTime =
      new Date(quotation.reminderSentAt).getTime();

    if (!Number.isFinite(reminderTime)) {
      return false;
    }

    if (!quotation.responseAt) {
      return true;
    }

    const responseTime =
      new Date(quotation.responseAt).getTime();

    if (!Number.isFinite(responseTime)) {
      return false;
    }

    return reminderTime <= responseTime;
  }

  // =========================================================
  // CLIENT RESPONSE STAGE
  // =========================================================

  getClientResponseStageIndex(
    quotation: RequestDetailDto['quotations'][number]
  ): number {
    const responseStatus =
      (quotation.responseStatus ?? '').trim().toUpperCase();

    const hasResponded =
      responseStatus === 'ACCEPTED' ||
      responseStatus === 'ACCEPTED_BEFORE_DEADLINE' ||
      responseStatus === 'REJECTED';

    if (!hasResponded) {
      return -1;
    }

    if (this.wasReminderSentBeforeResponse(quotation)) {
      return 2;
    }

    return 1;
  }

  // =========================================================
  // TRACKING STAGE INDEX
  // =========================================================

  getTrackingStageIndex(
    quotation: RequestDetailDto['quotations'][number]
  ): number {
    const responseStatus =
      (quotation.responseStatus ?? '').trim().toUpperCase();

    const hasResponded =
      responseStatus === 'ACCEPTED' ||
      responseStatus === 'ACCEPTED_BEFORE_DEADLINE' ||
      responseStatus === 'REJECTED';

    if (hasResponded) {
      return this.getClientResponseStageIndex(quotation);
    }

    if (
      quotation.closedAt &&
      (quotation.closureReason ?? '').toUpperCase() === 'NO_RESPONSE'
    ) {
      return 4;
    }

    if (!quotation.sentAt) {
      return 0;
    }

    const sentTime = new Date(quotation.sentAt).getTime();

    if (!Number.isFinite(sentTime)) {
      return 0;
    }

    const elapsed = Math.max(0, Date.now() - sentTime);

    const reminderDueAfter =
      this.reminderAfterMinutes * 60 * 1000;

    const deadlineDueAfter =
      this.responseDeadlineMinutes * 60 * 1000;

    if (elapsed < reminderDueAfter) {
      return elapsed === 0 ? 0 : 1;
    }

    if (elapsed < deadlineDueAfter) {
      return quotation.reminderSentAt ? 3 : 2;
    }

    return 3;
  }

  // =========================================================
  // SHOW TIMELINE STAGES
  // =========================================================

  shouldShowTrackingStage(
    quotation: RequestDetailDto['quotations'][number],
    stageIndex: number
  ): boolean {
    const responseStatus =
      (quotation.responseStatus ?? '').trim().toUpperCase();

    const hasResponded =
      responseStatus === 'ACCEPTED' ||
      responseStatus === 'ACCEPTED_BEFORE_DEADLINE' ||
      responseStatus === 'REJECTED';

    if (!hasResponded) {
      return true;
    }

    const responseStage =
      this.getClientResponseStageIndex(quotation);

    return responseStage >= 0 && stageIndex <= responseStage;
  }

  // =========================================================
  // TRACKING OUTCOME
  // =========================================================

  getTrackingOutcome(
    quotation: RequestDetailDto['quotations'][number]
  ): string {
    const responseStatus =
      (quotation.responseStatus ?? '').trim().toUpperCase();

    if (
      responseStatus === 'ACCEPTED' ||
      responseStatus === 'ACCEPTED_BEFORE_DEADLINE'
    ) {
      return 'ACCEPTED';
    }

    if (responseStatus === 'REJECTED') {
      return 'REJECTED';
    }

    if (
      quotation.closedAt &&
      (quotation.closureReason ?? '').toUpperCase() === 'NO_RESPONSE'
    ) {
      return 'CLOSED';
    }

    const deadline = this.getTrackingDeadlineAt(quotation);

    if (deadline && Date.now() >= deadline.getTime()) {
      return 'DEADLINE_REACHED';
    }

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
  // SUMMARY CARD COUNTS
  // =========================================================

  get acceptedCount(): number {
    return this.summary?.accepted ?? 0;
  }

  get rejectedCount(): number {
    return this.summary?.rejected ?? 0;
  }

  get pendingCount(): number {
    return this.globalPendingApprovalCount;
  }

  get closedCount(): number {
    return this.summary?.closed ?? 0;
  }

  get totalRequestCount(): number {
    return this.summary?.total ?? this.allRequests.length;
  }

  // =========================================================
  // FINAL INTERNAL USER APPROVAL COUNTS
  // =========================================================

  get userAcceptedCount(): number {
    return this.allRequests.filter(
      request => this.isInternallyApproved(request)
    ).length;
  }

  get userApprovedCount(): number {
    return this.userAcceptedCount;
  }

  get userRejectedCount(): number {
    return this.allRequests.filter(
      request => this.isInternallyRejected(request)
    ).length;
  }

  // =========================================================
  // FILTER LABELS
  // =========================================================

  get responseLabel(): string {
    switch (this.responseFilter.trim().toUpperCase()) {
      case 'ACCEPTED':
        return 'Client Accepted';
      case 'REJECTED':
        return 'Client Rejected';
      case 'PENDING':
        return 'Pending Internal Approval';
      case 'CLOSED':
        return 'Closed';
      case 'NOT_SENT':
        return 'Not sent';
      default:
        return 'All responses';
    }
  }

  get approvalLabel(): string {
    switch (this.approvalFilter.trim().toUpperCase()) {
      case 'APPROVED':
        return 'User Accepted';
      case 'REJECTED':
        return 'User Rejected';
      default:
        return '';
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
        (r.reference ?? '').toLowerCase().includes(search) ||
        (r.clientName ?? '').toLowerCase().includes(search) ||
        (r.clientCode ?? '').toLowerCase().includes(search) ||
        (r.destination ?? '').toLowerCase().includes(search) ||
        (r.insuranceType ?? '').toLowerCase().includes(search) ||
        (r.clientEmail ?? '').toLowerCase().includes(search);

      if (!matchesSearch) {
        return false;
      }

      const selectedResponse =
        this.responseFilter.trim().toUpperCase();

      const matchesResponse =
        !selectedResponse ||
        (
          selectedResponse === 'PENDING'
            ? this.isInternalApprovalPending(r)
            : this.getResponseStatus(r) === selectedResponse
        );

      const matchesApproval =
        !this.approvalFilter ||
        this.getInternalApprovalStatus(r) ===
          this.approvalFilter.trim().toUpperCase();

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
  // DETAIL FIELD ORDERING
  // =========================================================

  private normalizeFieldKey(key: string): string {
    return key
      .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
      .replace(/[_-]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .toLowerCase();
  }

  private getFieldPriority(key: string): number {
    const normalized = this.normalizeFieldKey(key);

    if (/^(name|full name|client name|first name|last name|given name|surname)$/.test(normalized)) return 10;
    if (/^(email|email id|email address|client email)$/.test(normalized)) return 20;
    if (/^(phone|phone number|mobile|mobile number|contact number|telephone|contact phone)$/.test(normalized)) return 30;
    if (/^(date of birth|dob|birth date)$/.test(normalized)) return 40;
    if (/^(gender|sex)$/.test(normalized)) return 50;
    if (/^(nationality|citizenship)$/.test(normalized)) return 60;
    if (/^(country of residence|residence country|residential country)$/.test(normalized)) return 70;
    if (/^(state|province|city|district|postal code|zip code|pincode|pin code)$/.test(normalized)) return 80;
    if (/^(address|residential address|permanent address|street address)$/.test(normalized)) return 90;
    if (/^(insurance type|insurance|insurance category)$/.test(normalized)) return 100;
    if (/^(policy type|policy|plan type|plan)$/.test(normalized)) return 110;
    if (/^(origin|departure|departure country)$/.test(normalized)) return 120;
    if (/^(destination|destination country|travel destination)$/.test(normalized)) return 130;
    if (/^(travel start date|start date|departure date|from date)$/.test(normalized)) return 140;
    if (/^(travel end date|end date|return date|to date)$/.test(normalized)) return 150;
    if (/^(travel dates|date of travel)$/.test(normalized)) return 160;
    if (/^(purpose|purpose of travel|travel purpose)$/.test(normalized)) return 170;
    if (/^(travellers|travelers|number of travellers|number of travelers|number of persons)$/.test(normalized)) return 180;
    if (/^(identity type|identity document type|document type|id type)$/.test(normalized)) return 190;
    if (/^(identity number|identity document number|document number|id number|passport number)$/.test(normalized)) return 200;
    if (/^(document expiry date|expiry date|expiration date)$/.test(normalized)) return 210;

    return 1000;
  }

  // =========================================================
  // FORMAT FIELD LABELS FOR DISPLAY
  // =========================================================

  private formatFieldLabel(key: string): string {
    const normalized = key
      .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
      .replace(/[_-]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();

    const specialLabels: Record<string, string> = {
      'dob': 'Date of Birth',
      'email': 'Email',
      'email id': 'Email ID',
      'email address': 'Email Address',
      'phone': 'Phone Number',
      'phone number': 'Phone Number',
      'mobile': 'Mobile Number',
      'mobile number': 'Mobile Number',
      'id': 'ID',
      'id number': 'ID Number',
      'id type': 'ID Type',
      'dob date': 'Date of Birth',
      'zip code': 'ZIP Code',
      'pin code': 'PIN Code',
      'pincode': 'PIN Code'
    };

    const special = specialLabels[normalized.toLowerCase()];

    if (special) {
      return special;
    }

    return normalized.replace(/\b\w/g, char => char.toUpperCase());
  }

  get fieldEntries(): { key: string; value: string }[] {
    const fields = this.detail?.fields ?? {};

    return Object.entries(fields)
      .map(([key, value], index) => ({
        key: this.formatFieldLabel(key),
        value: value == null || value === ''
          ? '-'
          : String(value),
        priority: this.getFieldPriority(key),
        originalIndex: index
      }))
      .sort((a, b) =>
        a.priority - b.priority ||
        a.originalIndex - b.originalIndex
      )
      .map(({ key, value }) => ({
        key,
        value
      }));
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

  // =========================================================
  // APPLY GROUP AND STATUS FILTERS
  // =========================================================

  applyFilters(): void {
    this.currentPage = 0;

    this.navigateQuery({
      group: this.group || null,
      status: this.status || null,
      response: null,
      approval: null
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

  // =========================================================
  // CLIENT RESPONSE / INTERNAL PENDING CARD FILTERS
  // =========================================================

  filterResponse(response: string): void {
    this.responseFilter = response.trim().toUpperCase();
    this.approvalFilter = '';
    this.group = '';
    this.status = '';

    this.currentPage = 0;

    this.navigateQuery({
      group: null,
      status: null,
      response: this.responseFilter || null,
      approval: null
    });
  }

  // =========================================================
  // INTERNAL USER / ADMIN APPROVAL CARD FILTERS
  // =========================================================

  filterApproval(approval: string): void {
    this.approvalFilter = approval.trim().toUpperCase();
    this.responseFilter = '';
    this.group = '';
    this.status = '';

    this.currentPage = 0;

    this.navigateQuery({
      group: null,
      status: null,
      response: null,
      approval: this.approvalFilter || null
    });
  }

  // =========================================================
  // OPEN REQUEST DETAILS
  // =========================================================

  select(r: RequestDto): void {
    this.navigateQuery({
      id: String(r.id)
    });
  }

  // =========================================================
  // CLOSE REQUEST DETAILS
  // =========================================================

  closeDetail(): void {
    this.navigateQuery({
      id: null
    });
  }

  // =========================================================
  // REFRESH
  // =========================================================

  refresh(): void {
    this.loading = true;
    this.poller.refresh();

    if (this.selectedId !== null) {
      this.loadRequestDetail(this.selectedId);
    }
  }

  // =========================================================
  // CLEAR FILTERS
  // =========================================================

  clearFilters(): void {
    this.searchText = '';
    this.showSearchSuggestions = false;
    this.currentPage = 0;

    this.navigateQuery({
      group: null,
      status: null,
      response: null,
      approval: null
    });
  }

  // =========================================================
  // BACK NAVIGATION
  // =========================================================

  goBack(): void {
    goBackOrHome(this.location, this.router);
  }
}
