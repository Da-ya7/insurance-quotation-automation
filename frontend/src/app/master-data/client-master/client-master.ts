
import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { ClientAvatarComponent } from '../../shared/client-avatar/client-avatar.component';

import {
  ApiService,
  ClientDto,
  ClientVersionDto
} from '../../core/api.service';

interface InsuranceQuotation {
  quotationId: number;
  quotationNumber: string;
  versionNo: number;
  premiumAmount: number;
  taxAmount: number;
  totalAmount: number;
  currency: string;
  quotationStatus: string;
  createdAt: string | null;
  sentAt: string | null;
}

interface ClientInsuranceDetail {
  requestId: number;
  policyType: string | null;
  purposeOfTravel: string | null;
  requestStatus: string;
  requestCreatedAt: string | null;
  additionalDetails: Record<string, string>;
  quotations: InsuranceQuotation[];
}

interface QuotationHistoryEntry {
  quotation: InsuranceQuotation;
  requestId: number;
  policyType: string | null;
  purposeOfTravel: string | null;
}

interface VersionComparisonField {
  field: string;
  label: string;
  previousValue: string;
  updatedValue: string;
  changed: boolean;
}

interface AdditionalDetailItem {
  key: string;
  label: string;
  value: string;
}

interface AdditionalDetailGroup {
  title: string;
  items: AdditionalDetailItem[];
}

type HistoryPopupType = 'requests' | 'quotations' | null;

@Component({
  selector: 'app-client-master',
  standalone: true,
  imports: [CommonModule, FormsModule, ClientAvatarComponent],
  templateUrl: './client-master.html',
  styleUrl: './client-master.css'
})
export class ClientMaster implements OnInit {

  clients: ClientDto[] = [];
  filteredClients: ClientDto[] = [];

  selectedClient: ClientDto | null = null;

  // CLIENT VERSION HISTORY
  clientVersions: ClientVersionDto[] = [];
  selectedVersion: ClientVersionDto | null = null;
  previousVersion: ClientVersionDto | null = null;

  comparisonPersonalFields: VersionComparisonField[] = [];
  comparisonIdentityFields: VersionComparisonField[] = [];

  // IDENTITY NUMBER REVEAL
  identityNumberVisible = false;
  identityNumberLoading = false;
  identityNumberFull = '';
  identityNumberError = '';

  private identityNumberRequestClientId: number | null = null;

  // REQUEST AND QUOTATION HISTORY POPUP
  historyPopupType: HistoryPopupType = null;

  // INSURANCE DETAILS
  insuranceDetails: ClientInsuranceDetail[] = [];
  insuranceLoading = false;
  insuranceError = '';

  // SEARCH
  searchName = '';
  searchPhone = '';
  searchId = '';
  searchEmail = '';

  // AUTOCOMPLETE VISIBILITY
  showNameSuggestions = false;
  showPhoneSuggestions = false;
  showIdSuggestions = false;
  showEmailSuggestions = false;

  loading = false;
  popupLoading = false;
  errorMessage = '';

  constructor(
    private api: ApiService,
    private http: HttpClient
  ) {}

  ngOnInit(): void {
    this.loadClients();
  }

  // =====================================================
// SEARCH INPUT RESTRICTIONS
// =====================================================

/**
 * Client Name:
 * Only alphabet letters and spaces are allowed.
 * Suggestions appear only when text is entered.
 */
onNameSearchChange(value: string): void {
  this.searchName = (value || '').replace(/[^a-zA-Z ]/g, '');
  this.showNameSuggestions = this.searchName.trim().length > 0;
  this.onSearchChange();
}

sanitizeNameInput(event: Event): void {
  const input = event.target as HTMLInputElement;
  const sanitized = input.value.replace(/[^a-zA-Z ]/g, '');

  if (input.value !== sanitized) {
    input.value = sanitized;
  }

  this.searchName = sanitized;
  this.showNameSuggestions = sanitized.trim().length > 0;
  this.onSearchChange();
}

/**
 * Phone Number:
 * Only digits are allowed.
 */
onPhoneSearchChange(value: string): void {
  this.searchPhone = (value || '').replace(/[^0-9]/g, '');
  this.showPhoneSuggestions = this.searchPhone.length > 0;
  this.onSearchChange();
}

sanitizePhoneInput(event: Event): void {
  const input = event.target as HTMLInputElement;
  const sanitized = input.value.replace(/[^0-9]/g, '');

  if (input.value !== sanitized) {
    input.value = sanitized;
  }

  this.searchPhone = sanitized;
  this.showPhoneSuggestions = sanitized.length > 0;
  this.onSearchChange();
}

/**
 * Client ID:
 * Allows numbers and client-code characters.
 * Suggestions appear only when text is entered.
 */
onIdSearchChange(value: string): void {
  this.searchId = (value || '')
    .toLowerCase()
    .replace(/[^a-z0-9-]/g, '');

  this.showIdSuggestions = this.searchId.trim().length > 0;
  this.onSearchChange();
}

sanitizeIdInput(event: Event): void {
  const input = event.target as HTMLInputElement;

  const sanitized = input.value
    .toLowerCase()
    .replace(/[^a-z0-9-]/g, '');

  if (input.value !== sanitized) {
    input.value = sanitized;
  }

  this.searchId = sanitized;
  this.showIdSuggestions = sanitized.trim().length > 0;
  this.onSearchChange();
}

/**
 * Email:
 * Only lowercase letters, numbers and common email symbols.
 * Maximum 25 characters.
 */
onEmailSearchChange(value: string): void {
  this.searchEmail = (value || '')
    .toLowerCase()
    .replace(/[^a-z0-9@._+-]/g, '')
    .slice(0, 25);

  this.showEmailSuggestions = this.searchEmail.trim().length > 0;
  this.onSearchChange();
}

sanitizeEmailInput(event: Event): void {
  const input = event.target as HTMLInputElement;

  const sanitized = input.value
    .toLowerCase()
    .replace(/[^a-z0-9@._+-]/g, '')
    .slice(0, 25);

  if (input.value !== sanitized) {
    input.value = sanitized;
  }

  this.searchEmail = sanitized;
  this.showEmailSuggestions = sanitized.trim().length > 0;
  this.onSearchChange();
}
  // =====================================================
  // AUTOCOMPLETE SUGGESTIONS
  // =====================================================

  get nameSuggestions(): string[] {
    const query = this.searchName.trim().toLowerCase();

    if (!query) {
      return [];
    }

    return [...new Set(
      this.clients
        .map(client => (client.name || '').trim())
        .filter(name =>
          name.toLowerCase().startsWith(query)
        )
    )].slice(0, 10);
  }

  get phoneSuggestions(): string[] {
    const query = this.searchPhone.trim();

    if (!query) {
      return [];
    }

    return [...new Set(
      this.clients
        .map(client => (client.phone || '').trim())
        .filter(phone =>
          phone.startsWith(query)
        )
    )].slice(0, 10);
  }

  get idSuggestions(): string[] {
    const query = this.searchId.trim().toLowerCase();

    if (!query) {
      return [];
    }

    return [...new Set(
      this.clients
        .flatMap(client => [
          String(client.id),
          client.clientCode || ''
        ])
        .filter(value =>
          value.toLowerCase().startsWith(query)
        )
    )].slice(0, 10);
  }

  get emailSuggestions(): string[] {
    const query = this.searchEmail.trim().toLowerCase();

    if (!query) {
      return [];
    }

    return [...new Set(
      this.clients
        .map(client => (client.email || '').trim().toLowerCase())
        .filter(email =>
          email.startsWith(query)
        )
    )].slice(0, 10);
  }

  // =====================================================
  // SELECT AUTOCOMPLETE SUGGESTIONS
  // =====================================================

  selectNameSuggestion(value: string): void {
    this.searchName = value;
    this.showNameSuggestions = false;
    this.onSearchChange();
  }

  selectPhoneSuggestion(value: string): void {
    this.searchPhone = value;
    this.showPhoneSuggestions = false;
    this.onSearchChange();
  }

  selectIdSuggestion(value: string): void {
    this.searchId = value;
    this.showIdSuggestions = false;
    this.onSearchChange();
  }

  selectEmailSuggestion(value: string): void {
    this.searchEmail = value;
    this.showEmailSuggestions = false;
    this.onSearchChange();
  }

  // =====================================================
  // CLOSE AUTOCOMPLETE SUGGESTIONS
  // =====================================================

  hideNameSuggestions(): void {
    this.showNameSuggestions = false;
  }

  hidePhoneSuggestions(): void {
    this.showPhoneSuggestions = false;
  }

  hideIdSuggestions(): void {
    this.showIdSuggestions = false;
  }

  hideEmailSuggestions(): void {
    this.showEmailSuggestions = false;
  }

  closeAllSearchSuggestions(): void {
    this.showNameSuggestions = false;
    this.showPhoneSuggestions = false;
    this.showIdSuggestions = false;
    this.showEmailSuggestions = false;
  }

  // =====================================================
  // COMPARISON AND HISTORY GETTERS
  // =====================================================

  get comparisonRows(): VersionComparisonField[] {
    return [
      ...this.comparisonPersonalFields,
      ...this.comparisonIdentityFields
    ];
  }

  get totalInsuranceRequests(): number {
    return this.insuranceDetails.length;
  }

  get totalQuotationVersions(): number {
    return (this.insuranceDetails || []).reduce(
      (total, insurance) =>
        total + (insurance.quotations?.length || 0),
      0
    );
  }

  get quotationHistoryEntries(): QuotationHistoryEntry[] {
    return (this.insuranceDetails || []).flatMap(insurance =>
      (insurance.quotations || []).map(quotation => ({
        quotation,
        requestId: insurance.requestId,
        policyType: insurance.policyType,
        purposeOfTravel: insurance.purposeOfTravel
      }))
    );
  }

  get sortedQuotationHistoryEntries(): QuotationHistoryEntry[] {
    return [...this.quotationHistoryEntries].sort((a, b) => {
      const dateA = a.quotation.createdAt
        ? new Date(a.quotation.createdAt).getTime()
        : 0;

      const dateB = b.quotation.createdAt
        ? new Date(b.quotation.createdAt).getTime()
        : 0;

      const validDateA = Number.isFinite(dateA) ? dateA : 0;
      const validDateB = Number.isFinite(dateB) ? dateB : 0;

      return validDateB - validDateA;
    });
  }

  get sortedInsuranceDetails(): ClientInsuranceDetail[] {
    return [...(this.insuranceDetails || [])].sort((a, b) => {
      const dateA = a.requestCreatedAt
        ? new Date(a.requestCreatedAt).getTime()
        : 0;

      const dateB = b.requestCreatedAt
        ? new Date(b.requestCreatedAt).getTime()
        : 0;

      const validDateA = Number.isFinite(dateA) ? dateA : 0;
      const validDateB = Number.isFinite(dateB) ? dateB : 0;

      return validDateB - validDateA;
    });
  }

  // =====================================================
  // ADDITIONAL DETAIL LABELS
  // =====================================================

  private readonly additionalDetailLabels: Record<string, string> = {
    name: 'Applicant Name',
    applicantName: 'Applicant Name',
    email: 'Email Address',
    phone: 'Phone Number',
    phoneNumber: 'Phone Number',
    passportNumber: 'Passport Number',
    identityNumber: 'Identity Document Number',
    documentNumber: 'Document Number',
    policyType: 'Policy Type',
    purposeOfTravel: 'Purpose of Travel',
    originCountry: 'Country of Origin',
    destinationCountry: 'Destination Country',
    travelStartDate: 'Travel Start Date',
    travelEndDate: 'Travel End Date',
    travellers: 'Number of Travellers',
    numberOfTravellers: 'Number of Travellers',
    dateOfBirth: 'Date of Birth',
    gender: 'Gender',
    nationality: 'Nationality',
    countryOfResidence: 'Country of Residence'
  };

  private normalizeDetailKey(key: string): string {
    return key
      .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
      .replace(/[_-]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .toLowerCase()
      .replace(/\s/g, '');
  }

  formatAdditionalDetailLabel(key: string): string {
    const normalizedKey = this.normalizeDetailKey(key);

    const knownLabel = Object.entries(
      this.additionalDetailLabels
    ).find(
      ([labelKey]) =>
        this.normalizeDetailKey(labelKey) === normalizedKey
    );

    if (knownLabel) {
      return knownLabel[1];
    }

    return key
      .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
      .replace(/[_-]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .replace(/\b\w/g, letter => letter.toUpperCase());
  }

  formatAdditionalDetailValue(
    key: string,
    value: unknown
  ): string {
    if (
      value === null ||
      value === undefined ||
      String(value).trim() === ''
    ) {
      return 'Not available';
    }

    const normalizedKey = this.normalizeDetailKey(key);

    if (
      normalizedKey.includes('passportnumber') ||
      normalizedKey.includes('identitynumber') ||
      normalizedKey.includes('documentnumber')
    ) {
      const documentNumber = String(value).trim();

      if (documentNumber.length <= 4) {
        return '••••';
      }

      return '••••' + documentNumber.slice(-4);
    }

    if (
      normalizedKey.includes('date') &&
      /^\d{4}-\d{2}-\d{2}/.test(String(value))
    ) {
      const date = new Date(
        String(value).substring(0, 10) + 'T00:00:00'
      );

      if (!isNaN(date.getTime())) {
        return date.toLocaleDateString('en-GB', {
          day: '2-digit',
          month: 'short',
          year: 'numeric'
        });
      }
    }

    return String(value);
  }

  getAdditionalDetailGroups(
    details: Record<string, string> | null | undefined
  ): AdditionalDetailGroup[] {
    if (!details) {
      return [];
    }

    const applicantKeys = [
      'name',
      'applicantname',
      'email',
      'phone',
      'phonenumber',
      'dateofbirth',
      'gender',
      'nationality',
      'countryofresidence'
    ];

    const travelKeys = [
      'policytype',
      'purposeoftravel',
      'origincountry',
      'destinationcountry',
      'travelstartdate',
      'travelenddate',
      'travellers',
      'numberoftravellers'
    ];

    const applicant: AdditionalDetailItem[] = [];
    const travel: AdditionalDetailItem[] = [];
    const other: AdditionalDetailItem[] = [];

    Object.entries(details).forEach(([key, value]) => {
      const normalizedKey = this.normalizeDetailKey(key);

      const item: AdditionalDetailItem = {
        key,
        label: this.formatAdditionalDetailLabel(key),
        value: this.formatAdditionalDetailValue(key, value)
      };

      if (applicantKeys.includes(normalizedKey)) {
        applicant.push(item);
      } else if (travelKeys.includes(normalizedKey)) {
        travel.push(item);
      } else {
        other.push(item);
      }
    });

    const groups: AdditionalDetailGroup[] = [];

    if (applicant.length > 0) {
      groups.push({
        title: 'Applicant Details',
        items: applicant
      });
    }

    if (travel.length > 0) {
      groups.push({
        title: 'Travel Details',
        items: travel
      });
    }

    if (other.length > 0) {
      groups.push({
        title: 'Additional Information',
        items: other
      });
    }

    return groups;
  }

  // =====================================================
  // REQUEST STATUS
  // =====================================================

  getRequestStatusLabel(
    status: string | null | undefined
  ): string {
    if (!status) {
      return 'Not available';
    }

    return status
      .replace(/[_-]/g, ' ')
      .toLowerCase()
      .replace(/\b\w/g, letter => letter.toUpperCase());
  }

  getRequestStatusClass(
    status: string | null | undefined
  ): string {
    const normalized = (status || '').toUpperCase();

    if (
      normalized.includes('MISSING') ||
      normalized.includes('FAILED') ||
      normalized.includes('REJECTED')
    ) {
      return 'request-status-warning';
    }

    if (
      normalized.includes('SENT') ||
      normalized.includes('GENERATED') ||
      normalized.includes('APPROVED')
    ) {
      return 'request-status-success';
    }

    if (
      normalized.includes('WAITING') ||
      normalized.includes('PENDING')
    ) {
      return 'request-status-pending';
    }

    return 'request-status-neutral';
  }

  // =====================================================
  // LOAD CLIENTS
  // =====================================================

  loadClients(): void {
    this.loading = true;
    this.errorMessage = '';

    this.api.clients().subscribe({
      next: (data: ClientDto[]) => {
        this.clients = data || [];
        this.filteredClients = [...this.clients];
        this.loading = false;
        this.onSearchChange();
      },
      error: (error: unknown) => {
        console.error('Unable to load clients:', error);
        this.errorMessage =
          'Unable to load client records. Please try again.';
        this.loading = false;
      }
    });
  }

  // =====================================================
  // SEARCH FILTERING
  // =====================================================

  get hasSearchCriteria(): boolean {
    return !!(
      this.searchName.trim() ||
      this.searchPhone.trim() ||
      this.searchId.trim() ||
      this.searchEmail.trim()
    );
  }

  onSearchChange(): void {
    const name = this.searchName.trim().toLowerCase();
    const phone = this.searchPhone.trim();
    const id = this.searchId.trim().toLowerCase();
    const email = this.searchEmail.trim().toLowerCase();

    this.filteredClients = this.clients.filter(client => {
      const matchesName =
        !name || (client.name || '').toLowerCase().includes(name);

      const matchesPhone =
        !phone || (client.phone || '').includes(phone);

      const matchesId =
        !id ||
        String(client.id).toLowerCase().includes(id) ||
        (client.clientCode || '').toLowerCase().includes(id);

      const matchesEmail =
        !email || (client.email || '').toLowerCase().includes(email);

      return matchesName && matchesPhone && matchesId && matchesEmail;
    });
  }

  clearSearch(): void {
  this.searchName = '';
  this.searchPhone = '';
  this.searchId = '';
  this.searchEmail = '';

  this.closeAllSearchSuggestions();

  this.filteredClients = [...this.clients];
}

  // =====================================================
  // CLIENT DETAILS
  // =====================================================

  selectClient(client: ClientDto): void {
    this.selectedClient = client;

    this.clientVersions = [];
    this.selectedVersion = null;
    this.previousVersion = null;

    this.comparisonPersonalFields = [];
    this.comparisonIdentityFields = [];

    this.insuranceDetails = [];
    this.insuranceError = '';
    this.insuranceLoading = true;

    this.resetIdentityNumber();
    this.closeHistoryPopup();

    this.popupLoading = true;
    this.errorMessage = '';

    this.api.client(client.id).subscribe({
      next: (data: ClientDto) => {
        if (this.selectedClient?.id === client.id) {
          this.selectedClient = data;
          this.popupLoading = false;
        }
      },
      error: (error: unknown) => {
        console.error('Unable to load client details:', error);
        if (this.selectedClient?.id === client.id) {
          this.popupLoading = false;
        }
      }
    });

    this.loadClientVersions(client.id);
    this.loadInsuranceDetails(client.id);
  }

  // =====================================================
  // INSURANCE DETAILS
  // =====================================================

  loadInsuranceDetails(clientId: number): void {
    this.insuranceLoading = true;
    this.insuranceError = '';
    this.insuranceDetails = [];

    this.http.get<ClientInsuranceDetail[]>(
      `/api/clients/${clientId}/insurance-details`
    ).subscribe({
      next: (data: ClientInsuranceDetail[]) => {
        if (this.selectedClient?.id !== clientId) {
          return;
        }

        this.insuranceDetails = data || [];
        this.insuranceLoading = false;
      },
      error: (error: unknown) => {
        console.error(
          'Unable to load client insurance details:',
          error
        );

        if (this.selectedClient?.id === clientId) {
          this.insuranceError =
            'Unable to load insurance details. Please try again.';
          this.insuranceLoading = false;
        }
      }
    });
  }

  // =====================================================
  // IDENTITY NUMBER REVEAL
  // =====================================================

  toggleIdentityNumber(): void {
    if (this.identityNumberVisible) {
      this.identityNumberVisible = false;
      return;
    }

    if (this.identityNumberFull) {
      this.identityNumberVisible = true;
      return;
    }

    if (
      !this.selectedClient ||
      this.identityNumberLoading
    ) {
      return;
    }

    const clientId = this.selectedClient.id;

    this.identityNumberError = '';
    this.identityNumberLoading = true;
    this.identityNumberRequestClientId = clientId;

    this.http.get<{ identityNumber: string }>(
      `/api/clients/${clientId}/identity-number`
    ).subscribe({
      next: (response) => {
        if (
          this.selectedClient?.id !== clientId ||
          this.identityNumberRequestClientId !== clientId
        ) {
          return;
        }

        this.identityNumberFull =
          response?.identityNumber || '';

        this.identityNumberVisible =
          !!this.identityNumberFull;

        if (!this.identityNumberFull) {
          this.identityNumberError =
            'Identity number is not available.';
        }

        this.identityNumberLoading = false;
        this.identityNumberRequestClientId = null;
      },

      error: (error) => {
        console.error(
          'Unable to reveal identity number:',
          error
        );

        if (
          this.selectedClient?.id === clientId &&
          this.identityNumberRequestClientId === clientId
        ) {
          this.identityNumberError =
            error?.status === 404
              ? 'Identity number is not available.'
              : 'Unable to retrieve identity number. Please try again.';

          this.identityNumberLoading = false;
          this.identityNumberRequestClientId = null;
        }
      }
    });
  }

  resetIdentityNumber(): void {
    this.identityNumberVisible = false;
    this.identityNumberLoading = false;
    this.identityNumberFull = '';
    this.identityNumberError = '';
    this.identityNumberRequestClientId = null;
  }

  // =====================================================
  // REQUEST AND QUOTATION HISTORY POPUPS
  // =====================================================

  openRequestHistory(): void {
    this.historyPopupType = 'requests';
  }

  openQuotationHistory(): void {
    this.historyPopupType = 'quotations';
  }

  closeHistoryPopup(): void {
    this.historyPopupType = null;
  }

  // =====================================================
  // CLIENT VERSION HISTORY
  // =====================================================

  loadClientVersions(clientId: number): void {
    this.api.clientVersions(clientId).subscribe({
      next: (data: ClientVersionDto[]) => {
        if (this.selectedClient?.id !== clientId) {
          return;
        }

        this.clientVersions = (data || []).sort(
          (a, b) => b.versionNo - a.versionNo
        );
      },
      error: (error: unknown) => {
        console.error('Unable to load client versions:', error);
        if (this.selectedClient?.id === clientId) {
          this.clientVersions = [];
        }
      }
    });
  }

  openVersionDetails(version: ClientVersionDto): void {
    this.selectedVersion = version;

    this.previousVersion =
      this.clientVersions
        .filter(item => item.versionNo < version.versionNo)
        .sort((a, b) => b.versionNo - a.versionNo)[0] || null;

    this.comparisonPersonalFields = [];
    this.comparisonIdentityFields = [];

    if (!this.previousVersion) {
      return;
    }

    this.buildVersionComparison(
      this.previousVersion,
      version
    );
  }

  buildVersionComparison(
    previous: ClientVersionDto,
    updated: ClientVersionDto
  ): void {
    this.comparisonPersonalFields = [
      this.createComparisonField('Client Name', previous.name, updated.name),
      this.createComparisonField('Email', previous.email, updated.email),
      this.createComparisonField('Phone Number', previous.phone, updated.phone),
      this.createComparisonField('Date of Birth', previous.dateOfBirth, updated.dateOfBirth),
      this.createComparisonField('Gender', previous.gender, updated.gender),
      this.createComparisonField('Nationality', previous.nationality, updated.nationality),
      this.createComparisonField('Country of Residence', previous.countryOfResidence, updated.countryOfResidence)
    ];

    this.comparisonIdentityFields = [
      this.createComparisonField('Identity Document Type', previous.identityType, updated.identityType),
      this.createComparisonField('Issuing Country', previous.identityCountry, updated.identityCountry),
      this.createComparisonField('Identity Document Number', this.getIdentityNumber(previous), this.getIdentityNumber(updated)),
      this.createComparisonField('Verification Status', this.getVerificationStatus(previous.otpVerified), this.getVerificationStatus(updated.otpVerified))
    ];
  }

  createComparisonField(
    label: string,
    previousValue: unknown,
    updatedValue: unknown
  ): VersionComparisonField {
    const previousText =
      this.formatComparisonValue(previousValue);

    const updatedText =
      this.formatComparisonValue(updatedValue);

    return {
      field: label,
      label,
      previousValue: previousText,
      updatedValue: updatedText,
      changed: this.areValuesDifferent(
        previousText,
        updatedText
      )
    };
  }

  formatComparisonValue(value: unknown): string {
    if (
      value === null ||
      value === undefined ||
      String(value).trim() === ''
    ) {
      return 'Not available';
    }

    if (typeof value === 'boolean') {
      return value ? 'Yes' : 'No';
    }

    return String(value);
  }

  areValuesDifferent(
    previousValue: string,
    updatedValue: string
  ): boolean {
    return previousValue.trim() !== updatedValue.trim();
  }

  get totalChangedFields(): number {
    return this.comparisonRows.filter(
      field => field.changed
    ).length;
  }

  get totalComparedFields(): number {
    return this.comparisonRows.length;
  }

  get isFirstVersion(): boolean {
    return !!(
      this.selectedVersion &&
      !this.previousVersion
    );
  }

  closeVersionDetails(): void {
    this.selectedVersion = null;
    this.previousVersion = null;

    this.comparisonPersonalFields = [];
    this.comparisonIdentityFields = [];
  }

  // =====================================================
  // CLOSE CLIENT POPUP
  // =====================================================

  closePopup(): void {
    this.closeVersionDetails();
    this.closeHistoryPopup();
    this.resetIdentityNumber();

    this.selectedClient = null;
    this.clientVersions = [];

    this.insuranceDetails = [];
    this.insuranceError = '';
    this.insuranceLoading = false;

    this.popupLoading = false;
  }

  // =====================================================
  // COMMON HELPERS
  // =====================================================

  getClientInitial(
    name: string | null | undefined
  ): string {
    return name?.trim().charAt(0).toUpperCase() || 'C';
  }

  getIdentityNumber(
    client: ClientDto | ClientVersionDto
  ): string {
    return client.identityNumberMasked || 'Not available';
  }

  getVerificationStatus(
    verified: boolean | null | undefined
  ): string {
    return verified ? 'Verified' : 'Not verified';
  }

  getChangedFields(
    fields: string | string[] | null | undefined
  ): string {
    if (Array.isArray(fields)) {
      return fields.length
        ? fields.join(', ')
        : 'Not available';
    }

    return fields || 'Not available';
  }

  getVersionDate(
    date: string | null | undefined
  ): Date | null {
    return date ? new Date(date) : null;
  }

  getObjectKeys(
    value: Record<string, any> | null | undefined
  ): string[] {
    return value ? Object.keys(value) : [];
  }

  // =====================================================
  // TRACK BY
  // =====================================================

  trackByVersion(
    index: number,
    version: ClientVersionDto
  ): number {
    return version.versionNo;
  }

  trackByInsurance(
    index: number,
    insurance: ClientInsuranceDetail
  ): number {
    return insurance.requestId;
  }

  trackByQuotation(
    index: number,
    entry: QuotationHistoryEntry
  ): number {
    return entry.quotation.quotationId;
  }
}
