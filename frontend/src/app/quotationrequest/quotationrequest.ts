 
import { ChangeDetectorRef, Component, inject } from '@angular/core';
import { CommonModule, Location } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { HttpClient } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin } from 'rxjs';
 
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
 
  // Reminder after 5 minutes; automatic closure after 10 minutes.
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
  detailLoading = false;
 
  private detailLoadSequence = 0;
 
  searchText = '';
  group = '';
  status = '';
 
  responseFilter = '';
  approvalFilter = '';
 
  selectedId: number | null = null;
 
  // Automatically scroll to the selected request details.
  private shouldScrollToDetails = false;
 
  loading = true;
  errorMessage = '';
  lastUpdated: Date | null = null;
 
  // Internal approval action state.
  approvalActionRequestId: number | null = null;
  approvalMessage = '';
  approvalError = '';
 
  // Shared centred confirmation popup.
  showApprovalConfirm = false;
  pendingApprovalRequestId: number | null = null;
  pendingDecision: 'APPROVED' | 'REJECTED' | null = null;
 
  // Identifies a Viewer submission confirmation.
  pendingViewerSubmission = false;
 
  // =========================================================
  // USER ROLE
  // =========================================================
 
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
 
  // =========================================================
  // AUTOMATIC POLLING
  // LOAD REQUEST LIST AND SUMMARY
  // =========================================================
 
  private poller = startPolling(
    () => forkJoin({
      list: this.api.requests(this.status, this.group),
      summary: this.api.requestSummary()
    }),
 
    ({ list, summary }) => {
 
      this.requests = list;
      this.summary = summary;
 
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
 
        // Ignore an outdated response if another request
        // has been selected while this request was loading.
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
 
        // Scroll only after the selected request details load.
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
  // THIS REPRESENTS THE LATEST QUOTATION RESPONSE.
  // =========================================================
 
  getResponseStatus(request: RequestDto): string {
 
    const responseStatus =
      (request.responseStatus ?? '').trim().toUpperCase();
 
    // Client acceptance takes priority over closure.
    if (
      responseStatus === 'ACCEPTED' ||
      responseStatus === 'ACCEPTED_BEFORE_DEADLINE'
    ) {
      return 'ACCEPTED';
    }
 
    if (responseStatus === 'REJECTED') {
      return 'REJECTED';
    }
 
    // Closed without a client response.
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
 
    // Quotation sent, waiting for the client's response.
    return 'PENDING';
  }
 
  // =========================================================
  // CHECK WHETHER THE CLIENT HAS RESPONDED
  // =========================================================
 
  hasClientResponded(request: RequestDto): boolean {
 
    const responseStatus = this.getResponseStatus(request);
 
    return responseStatus === 'ACCEPTED'
      || responseStatus === 'REJECTED';
  }
 
  // =========================================================
  // CHECK WHETHER THE CLIENT HAS ACCEPTED
  // ONLY CLIENT ACCEPTANCE ALLOWS INTERNAL APPROVAL.
  // =========================================================
 
  hasClientAccepted(request: RequestDto): boolean {
    return this.getResponseStatus(request) === 'ACCEPTED';
  }
 
  // =========================================================
  // INTERNAL APPROVAL STATUS
  // THIS IS SEPARATE FROM THE CLIENT EMAIL RESPONSE.
  // =========================================================
 
  getInternalApprovalStatus(request: RequestDto): string {
 
    return (request.approvalStatus ?? '').trim().toUpperCase();
  }
 
  isInternallyApproved(request: RequestDto): boolean {
    return this.getInternalApprovalStatus(request) === 'APPROVED';
  }
 
  isInternallyRejected(request: RequestDto): boolean {
    return this.getInternalApprovalStatus(request) === 'REJECTED';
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
  // ADMIN / APPROVER BUTTON VISIBILITY
  // ONLY CLIENT-ACCEPTED REQUESTS CAN BE DECIDED.
  // =========================================================
 
  canDecideRequest(request: RequestDto): boolean {
 
    if (!this.isApprover) {
      return false;
    }
 
    // A client rejection, pending response, or closed request
    // must never allow an internal approval decision.
    if (!this.hasClientAccepted(request)) {
      return false;
    }
 
    const approvalStatus =
      this.getInternalApprovalStatus(request);
 
    // A pending Viewer submission can still be decided.
    // Final decisions cannot be changed.
    return !approvalStatus || approvalStatus === 'PENDING';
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
 
    if (!request) {
      this.approvalError =
        'Request not found. Please refresh the page.';
      return;
    }
 
    // Viewer cannot submit a request unless the client accepted.
    if (!this.hasClientAccepted(request)) {
      this.approvalError =
        'Only a client-accepted quotation can be submitted for internal approval.';
      return;
    }
 
    if (this.getInternalApprovalStatus(request)) {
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
      this.approvalError =
        'Request not found. Please refresh the page.';
      return;
    }
 
    // Client rejection must block BOTH internal decisions.
    if (!this.hasClientAccepted(request)) {
      this.approvalError =
        'The client must accept the quotation before an internal approval decision.';
      return;
    }
 
    const approvalStatus =
      this.getInternalApprovalStatus(request);
 
    if (
      approvalStatus === 'APPROVED' ||
      approvalStatus === 'REJECTED'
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
 
    const request = this.requests.find(r => r.id === requestId);
 
    // Recheck client acceptance immediately before the API call.
    if (!request || !this.hasClientAccepted(request)) {
      this.approvalError =
        'Only a client-accepted quotation can be submitted for internal approval. Please refresh the page.';
      this.cdr.markForCheck();
      return;
    }
 
    if (this.getInternalApprovalStatus(request)) {
      this.approvalError =
        'An approval request has already been submitted or decided.';
      this.cdr.markForCheck();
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
 
    const request = this.requests.find(r => r.id === requestId);
 
    // Recheck client acceptance immediately before the API call.
    if (!request || !this.hasClientAccepted(request)) {
      this.approvalError =
        'Only a client-accepted quotation can receive an internal approval decision. Please refresh the page.';
      this.cdr.markForCheck();
      return;
    }
 
    const approvalStatus =
      this.getInternalApprovalStatus(request);
 
    if (
      approvalStatus === 'APPROVED' ||
      approvalStatus === 'REJECTED'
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
  // CLIENT EMAIL RESPONSE COUNTS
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
 
  // =========================================================
  // INTERNAL USER APPROVAL COUNTS
  // COUNTS USE ONLY INTERNAL APPROVAL STATUS.
  // =========================================================
 
  get userAcceptedCount(): number {
 
    return this.requests.filter(
      r => this.getInternalApprovalStatus(r) === 'APPROVED'
    ).length;
  }
 
  get userApprovedCount(): number {
    return this.userAcceptedCount;
  }
 
  get userRejectedCount(): number {
 
    return this.requests.filter(
      r => this.getInternalApprovalStatus(r) === 'REJECTED'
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
        return 'Pending';
 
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
  // CLIENT RESPONSE AND INTERNAL APPROVAL ARE SEPARATE.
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
 
      // Client Accepted / Client Rejected:
      // Filter only by the client's email response.
      const matchesResponse =
        !this.responseFilter ||
        this.getResponseStatus(r) ===
          this.responseFilter.trim().toUpperCase();
 
      // User Accepted / User Rejected:
      // Filter only by the internal Admin/Approver decision.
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
 
    // 1. Personal information
    if (
      /^(name|full name|client name|first name|last name|given name|surname)$/.test(normalized)
    ) return 10;
 
    if (
      /^(email|email id|email address|client email)$/.test(normalized)
    ) return 20;
 
    if (
      /^(phone|phone number|mobile|mobile number|contact number|telephone|contact phone)$/.test(normalized)
    ) return 30;
 
    if (
      /^(date of birth|dob|birth date)$/.test(normalized)
    ) return 40;
 
    if (
      /^(gender|sex)$/.test(normalized)
    ) return 50;
 
    // 2. Nationality and address information
    if (
      /^(nationality|citizenship)$/.test(normalized)
    ) return 60;
 
    if (
      /^(country of residence|residence country|residential country)$/.test(normalized)
    ) return 70;
 
    if (
      /^(state|province|city|district|postal code|zip code|pincode|pin code)$/.test(normalized)
    ) return 80;
 
    if (
      /^(address|residential address|permanent address|street address)$/.test(normalized)
    ) return 90;
 
    // 3. Insurance information
    if (
      /^(insurance type|insurance|insurance category)$/.test(normalized)
    ) return 100;
 
    if (
      /^(policy type|policy|plan type|plan)$/.test(normalized)
    ) return 110;
 
    // 4. Travel and insurance-specific information
    if (
      /^(origin|departure|departure country)$/.test(normalized)
    ) return 120;
 
    if (
      /^(destination|destination country|travel destination)$/.test(normalized)
    ) return 130;
 
    if (
      /^(travel start date|start date|departure date|from date)$/.test(normalized)
    ) return 140;
 
    if (
      /^(travel end date|end date|return date|to date)$/.test(normalized)
    ) return 150;
 
    if (
      /^(travel dates|date of travel)$/.test(normalized)
    ) return 160;
 
    if (
      /^(purpose|purpose of travel|travel purpose)$/.test(normalized)
    ) return 170;
 
    if (
      /^(travellers|travelers|number of travellers|number of travelers|number of persons)$/.test(normalized)
    ) return 180;
 
    // 5. Identity document information
    if (
      /^(identity type|identity document type|document type|id type)$/.test(normalized)
    ) return 190;
 
    if (
      /^(identity number|identity document number|document number|id number|passport number)$/.test(normalized)
    ) return 200;
 
    if (
      /^(document expiry date|expiry date|expiration date)$/.test(normalized)
    ) return 210;
 
    // Other submitted fields appear at the end.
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
  // CLIENT EMAIL RESPONSE CARD FILTERS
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
 
 