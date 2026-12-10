
import {
  ChangeDetectorRef,
  Component,
  inject
} from '@angular/core';

import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import {
  ApiService,
  DashboardStats
} from '../core/api.service';

import {
  currentRole,
  currentUserName
} from '../core/auth';

import {
  GROUP_COLORS,
  groupLabel,
  shortDate
} from '../core/format';

import { startPolling } from '../core/polling';

// ============================================================
// INTERFACES
// ============================================================

interface StatCard {
  title: string;
  icon: string;
  value: number;
  note: string;
  warn?: boolean;
  link: string;
  query?: Record<string, string>;
}

interface ChartPoint {
  x: number;
  y: number;
  label: string;
  requests: number;
  quotations: number;
}

interface GroupRow {
  group: string;
  label: string;
  count: number;
  percentage: number;
  color: string;
  link: Record<string, string>;
}

// ============================================================
// DASHBOARD COMPONENT
// ============================================================

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink
  ],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.css'
})
export class Dashboard {

  private api = inject(ApiService);
  private cdr = inject(ChangeDetectorRef);
  private router = inject(Router);

  // ==========================================================
  // USER DETAILS
  // ==========================================================

  readonly userName = currentUserName() || 'User';
  readonly role = currentRole();

  // ==========================================================
  // DASHBOARD DATA
  // ==========================================================

  stats: DashboardStats | null = null;

  cards: StatCard[] = [];

  groupRows: GroupRow[] = [];

  requestPoints: ChartPoint[] = [];

  quotationPoints: ChartPoint[] = [];

  requestLine = '';

  quotationLine = '';

  yTicks: { y: number; label: number }[] = [];

  xLabels: { x: number; label: string }[] = [];

  hasChartData = false;

  hasGroupData = false;

  loading = true;

  errorMessage = '';

  readonly W = 900;
  readonly H = 350;

  private readonly left = 60;
  private readonly right = 850;
  private readonly top = 40;
  private readonly bottom = 290;

  readonly shortDate = shortDate;

  showProfileMenu = false;

  searchQuery = '';

  // ==========================================================
  // SEARCH ITEMS
  // ==========================================================

  searchItems = [
    { name: 'Dashboard', route: '/dashboard' },
    { name: 'Incoming Emails', route: '/incoming-emails' },
    { name: 'Quotation Requests', route: '/quotation-requests' },
    { name: 'Missing Information', route: '/missing-information' },
    { name: 'Quotations', route: '/quotations' },
    { name: 'Clients', route: '/clients' },
    { name: 'Master Data', route: '/master-data' },
    { name: 'Reports', route: '/reports' },
    { name: 'Settings', route: '/settings' }
  ];

  get filteredItems() {

    const search = this.searchQuery.toLowerCase().trim();

    return search
      ? this.searchItems.filter(item =>
          item.name.toLowerCase().includes(search)
        )
      : [];
  }

  // ==========================================================
  // DASHBOARD AUTO REFRESH
  // ==========================================================

  private poller = startPolling(
    () => this.api.dashboardStats(),

    stats => {

      this.apply(stats);

      this.loading = false;

      this.errorMessage = '';

      this.cdr.markForCheck();
    },

    message => {

      this.errorMessage = message;

      this.loading = false;

      this.cdr.markForCheck();
    }
  );

  refresh(): void {
    this.poller.refresh();
  }

  // ==========================================================
  // APPLY DASHBOARD DATA
  // ==========================================================

  private apply(s: DashboardStats): void {

    this.stats = s;

    this.cards = [
      {
        title: 'Incoming Emails',
        icon: '📧',
        value: s.totalEmails,
        note: `${s.newRequestEmails} new requests · ${s.replyEmails} replies`,
        link: '/incoming-emails'
      },
      {
        title: 'Quotation Requests',
        icon: '📋',
        value: s.quotationRequests,
        note: `${s.requestsProcessing} processing`,
        link: '/quotation-requests'
      },
      {
        title: 'Missing Details',
        icon: '⚠️',
        value: s.requestsMissing,
        note: `${s.openMissingFields} open field(s)`,
        warn: s.requestsMissing > 0,
        link: '/missing-information',
        query: { status: 'OPEN' }
      },
      {
        title: 'Quotations Sent',
        icon: '📄',
        value: s.quotationsSent,
        note: `${s.quotationsNotSent} not sent yet`,
        link: '/quotations',
        query: { status: 'SENT' }
      }
    ];

    this.buildChart(s);

    this.buildGroups(s);
  }

  // ==========================================================
  // BUILD REQUEST STATUS GROUPS
  // ==========================================================

  private buildGroups(s: DashboardStats): void {

    const rows = s.requestsByGroup ?? [];

    const total = rows.reduce(
      (sum, row) => sum + row.count,
      0
    );

    this.hasGroupData = total > 0;

    this.groupRows = rows.map(row => ({

      group: row.group,

      label: row.label || groupLabel(row.group),

      count: row.count,

      percentage: total
        ? Math.round((row.count / total) * 100)
        : 0,

      color: GROUP_COLORS[row.group] ?? '#6b7280',

      link: {
        group: row.group
      }
    }));
  }

  // ==========================================================
  // BUILD CHART
  // ==========================================================

  private buildChart(s: DashboardStats): void {

    const days = s.dailyRequests ?? [];

    const rawMax = Math.max(
      0,
      ...days.map(day =>
        Math.max(day.requests, day.quotations)
      )
    );

    this.hasChartData = rawMax > 0;

    const max = this.niceMax(rawMax);

    const n = days.length;

    const stepX = n > 1
      ? (this.right - this.left) / (n - 1)
      : 0;

    const yOf = (value: number) =>
      this.bottom -
      (value / max) * (this.bottom - this.top);

    const xOf = (index: number) =>
      n > 1
        ? this.left + index * stepX
        : (this.left + this.right) / 2;

    const points = (
      key: 'requests' | 'quotations'
    ): ChartPoint[] =>

      days.map((day, index) => ({

        x: xOf(index),

        y: yOf(day[key]),

        label: day.date,

        requests: day.requests,

        quotations: day.quotations
      }));

    this.requestPoints = points('requests');

    this.quotationPoints = points('quotations');

    this.requestLine = this.requestPoints
      .map(point => `${point.x},${point.y}`)
      .join(' ');

    this.quotationLine = this.quotationPoints
      .map(point => `${point.x},${point.y}`)
      .join(' ');

    this.yTicks = [0, 1, 2, 3, 4].map(index => ({

      y: yOf((max / 4) * index),

      label: Math.round((max / 4) * index * 100) / 100
    }));

    this.xLabels = days
      .map((day, index) => ({

        x: xOf(index),

        label: day.date.slice(5)
      }))
      .filter((_, index) =>
        n <= 7 || index % 2 === 0 || index === n - 1
      );
  }

  // ==========================================================
  // CALCULATE CHART MAXIMUM
  // ==========================================================

  private niceMax(value: number): number {

    if (value <= 4) {
      return 4;
    }

    return Math.ceil(value / 4) * 4;
  }

  // ==========================================================
  // NAVIGATION
  // ==========================================================

  goToPage(route: string): void {

    this.router.navigate([route]);

    this.searchQuery = '';
  }

  // ==========================================================
  // PROFILE MENU
  // ==========================================================

  toggleProfileMenu(): void {

    this.showProfileMenu = !this.showProfileMenu;
  }

  // ==========================================================
  // LOGOUT
  // ==========================================================

  logout(): void {

    this.showProfileMenu = false;

    window.dispatchEvent(
      new Event('iqas-logout-request')
    );
  }
}
