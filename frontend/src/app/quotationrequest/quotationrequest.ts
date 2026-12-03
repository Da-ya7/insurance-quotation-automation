
import { ChangeDetectorRef, Component, inject } from '@angular/core';
import { CommonModule, Location } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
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

  selectedId: number | null = null;

  // Automatically scroll to the selected client's detail section.
  private shouldScrollToDetails = false;

  loading = true;
  errorMessage = '';
  lastUpdated: Date | null = null;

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

        const idParam = params.get('id');

        const id =
          idParam && /^\d+$/.test(idParam)
            ? Number(idParam)
            : null;

        const changed =
          g !== this.group ||
          s !== this.status ||
          response !== this.responseFilter ||
          id !== this.selectedId;

        if (
          g !== this.group ||
          s !== this.status ||
          response !== this.responseFilter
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
        this.selectedId = id;

        if (changed) {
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

  // =========================================================
  // DISPLAY STATUS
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

    // Client responded before the reminder.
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
  // RESPONSE COUNTS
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
  // RESPONSE FILTER LABEL
  // =========================================================

  get responseLabel(): string {

    switch (this.responseFilter) {
      case 'ACCEPTED':
        return 'Accepted';

      case 'REJECTED':
        return 'Rejected';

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

      return matchesSearch && matchesResponse;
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

    this.currentPage = 0;

    this.navigateQuery({
      group: group || null,
      status: null,
      response: null
    });
  }

  filterResponse(response: string): void {

    this.responseFilter = response;

    this.group = '';
    this.status = '';

    this.currentPage = 0;

    this.navigateQuery({
      group: null,
      status: null,
      response: response || null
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
      response: null
    });
  }

  goBack(): void {
    goBackOrHome(this.location, this.router);
  }
}
