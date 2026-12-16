
import {
  Component,
  computed,
  inject,
  signal,
  HostListener
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';

import {
  ApiService,
  ApplicantPayload,
  ExistingCustomerProfile,
  FormLink,
  FormLinkClient,
  PublicCountry,
  PublicForm,
  PublicIdentityType,
  PublicInsuranceType,
  SubmissionResult
} from '../core/api.service';

import { errorMessage } from '../core/http-error';

const PERSONAL = [
  'name',
  'email',
  'phone',
  'dateOfBirth',
  'gender',
  'nationality',
  'countryOfResidence'
] as const;

const IDENTITY_FIELDS = [
  'identityCountry',
  'identityType',
  'identityNumber'
] as const;

const APPLICANT_FIELDS = [
  ...PERSONAL,
  ...IDENTITY_FIELDS
] as const;

const SEARCHABLE_COUNTRY_FIELDS = [
  'countryOfResidence',
  'identityCountry',
  'passportCountry',
  'passportIssuingCountry',
  'originCountry',
  'departureCountry',
  'destinationCountry'
] as const;

type ConfiguredField = PublicForm['fields'][number] & {
  section?: string;
};

@Component({
  selector: 'app-client-form',
  imports: [FormsModule],
  templateUrl: './client-form.html',
  styleUrl: './client-form.css'
})
export class ClientForm {
  private api = inject(ApiService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);

  loading = signal(true);
  busy = signal(false);
  error = signal('');
  result = signal<SubmissionResult | null>(null);

  types = signal<PublicInsuranceType[]>([]);
  countries = signal<PublicCountry[]>([]);
  idTypes = signal<PublicIdentityType[]>([]);

  countrySearch: Record<string, string> = {};
  identityTypeSearch = '';
  openDropdown: string | null = null;

  activeCountryIndex: Record<string, number> = {};
  activeIdentityTypeIndex = 0;

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    const target = event.target;

    if (!(target instanceof Element)) {
      return;
    }

    const clickedInsideDropdown =
      target.closest('.cf-custom-dropdown');

    if (clickedInsideDropdown) {
      return;
    }

    if (this.openDropdown !== null) {
      this.openDropdown = null;
    }
  }

  // Existing-customer identity verification state.
  identityCheckRequired = signal(false);
  identityDateOfBirth = '';
  identityLast4 = '';

  form = signal<PublicForm | null>(null);
  link = signal<FormLink | null>(null);
  type = signal<string | null>(null);

  otpSent = signal(false);
  otpMsg = signal('');
  otpCode = '';

  unlocked = signal(false);

  challengeId = signal<string | null>(null);
  verificationToken = signal<string | null>(null);

  private loadedExistingClient = false;

  token: string | null = null;
  phoneCallingCode = '+91';

  a: ApplicantPayload = {
    name: null,
    email: null,
    phone: null,
    dateOfBirth: null,
    gender: null,
    nationality: null,
    countryOfResidence: null,
    identityCountry: null,
    identityType: null,
    identityNumber: null
  };

  values: Record<string, string> = {};

  locked = computed(() =>
    !!this.link()?.existingClient && !this.unlocked()
  );

  private normalizeGender(
    value: string | null | undefined
  ): string | null {
    const gender = String(value ?? '').trim().toLowerCase();

    if (!gender) {
      return null;
    }

    switch (gender) {
      case 'male':
        return 'Male';
      case 'female':
        return 'Female';
      case 'other':
        return 'Other';
      default:
        return gender.charAt(0).toUpperCase() + gender.slice(1);
    }
  }

  private configuredFields(): ConfiguredField[] {
    return (this.form()?.fields ?? []) as ConfiguredField[];
  }

  // ------------------------------------------------------------
  // DATE RESTRICTIONS
  // ------------------------------------------------------------

  private localDateString(date: Date): string {
    const year = date.getFullYear();
    const month = String(date.getMonth() + 1).padStart(2, '0');
    const day = String(date.getDate()).padStart(2, '0');

    return `${year}-${month}-${day}`;
  }

  maxDateOfBirth(): string {
    return this.localDateString(new Date());
  }

  minTravelStartDate(): string {
    const tomorrow = new Date();
    tomorrow.setDate(tomorrow.getDate() + 1);

    return this.localDateString(tomorrow);
  }

  private validateDateRestrictions(): boolean {
    const dateOfBirth = String(
      this.a.dateOfBirth ?? ''
    ).trim();

    if (dateOfBirth) {
      if (!this.isValidDateValue(dateOfBirth)) {
        this.error.set('Please enter a valid Date of Birth.');
        return false;
      }

      if (dateOfBirth > this.maxDateOfBirth()) {
        this.error.set(
          'Date of Birth cannot be a future date. Please select today or an earlier date.'
        );
        return false;
      }
    }

    if (this.type()?.toUpperCase() === 'TRAVEL') {
      const travelStartDate = String(
        this.values['travelStartDate'] ?? ''
      ).trim();

      const travelEndDate = String(
        this.values['travelEndDate'] ?? ''
      ).trim();

      if (travelStartDate) {
        if (!this.isValidDateValue(travelStartDate)) {
          this.error.set('Please enter a valid Travel Start Date.');
          return false;
        }

        if (travelStartDate < this.minTravelStartDate()) {
          this.error.set(
            'Travel Start Date must be at least tomorrow. Today and past dates are not allowed.'
          );
          return false;
        }
      }

      if (travelEndDate) {
        if (!this.isValidDateValue(travelEndDate)) {
          this.error.set('Please enter a valid Travel End Date.');
          return false;
        }

        if (
          travelStartDate &&
          travelEndDate <= travelStartDate
        ) {
          this.error.set(
            'Travel End Date must be at least one day after Travel Start Date.'
          );
          return false;
        }
      }
    }

    return true;
  }

  private isValidDateValue(value: string): boolean {
    const match = value.match(
      /^(\d{4})-(\d{2})-(\d{2})$/
    );

    if (!match) {
      return false;
    }

    const year = Number(match[1]);
    const month = Number(match[2]);
    const day = Number(match[3]);

    const date = new Date(
      Date.UTC(year, month - 1, day)
    );

    return (
      date.getUTCFullYear() === year &&
      date.getUTCMonth() === month - 1 &&
      date.getUTCDate() === day
    );
  }

  // ------------------------------------------------------------
  // FIELD NAME NORMALIZATION
  // ------------------------------------------------------------

  private normalizeFieldName(fieldName: string): string {
    return String(fieldName ?? '')
      .trim()
      .toLowerCase()
      .replace(/[^a-z0-9]/g, '');
  }

  private canonicalFieldName(fieldName: string): string {
    const field = this.normalizeFieldName(fieldName);

    switch (field) {
      case 'name':
      case 'fullname':
      case 'applicantname':
        return 'name';

      case 'email':
      case 'emailid':
      case 'applicantemail':
        return 'email';

      case 'phone':
      case 'mobilenumber':
      case 'phonenumber':
        return 'phone';

      case 'dateofbirth':
      case 'dob':
        return 'dateOfBirth';

      case 'gender':
        return 'gender';

      case 'nationality':
        return 'nationality';

      case 'countryofresidence':
        return 'countryOfResidence';

      case 'identitycountry':
        return 'identityCountry';

      case 'identitytype':
        return 'identityType';

      case 'identitynumber':
      case 'identitydocumentnumber':
      case 'documentnumber':
        return 'identityNumber';

      case 'passportno':
      case 'passportnumber':
        return 'passportNumber';

      case 'passportcountry':
        return 'passportCountry';

      case 'passportissuingcountry':
        return 'passportIssuingCountry';

      case 'origincountry':
        return 'originCountry';

      case 'departurecountry':
        return 'departureCountry';

      case 'destinationcountry':
        return 'destinationCountry';

      case 'travelstartdate':
        return 'travelStartDate';

      case 'travelenddate':
        return 'travelEndDate';

      case 'purposeoftravel':
        return 'purposeOfTravel';

      case 'travellers':
      case 'numberoftravellers':
      case 'travellercount':
        return 'travellers';

      default:
        return fieldName;
    }
  }

  private isIdentityField(fieldName: string): boolean {
    const canonical = this.canonicalFieldName(fieldName);

    return (IDENTITY_FIELDS as readonly string[]).includes(canonical);
  }

  private isPersonalDetailsField(fieldName: string): boolean {
    const canonical = this.canonicalFieldName(fieldName);

    if (this.isIdentityField(canonical)) {
      return false;
    }

    if ((PERSONAL as readonly string[]).includes(canonical)) {
      return true;
    }

    const configuredField = this.configuredFields().find(
      field =>
        this.canonicalFieldName(field.fieldName) === canonical
    );

    return String(configuredField?.section ?? '')
      .trim()
      .toUpperCase() === 'APPLICANT_DETAILS';
  }

  fieldsInSection(section: string): ConfiguredField[] {
    const expected = section.trim().toUpperCase();

    return this.configuredFields()
      .filter(field =>
        String(field.section ?? '').trim().toUpperCase() === expected
      )
      .sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0));
  }

  applicantFields = computed(() =>
    this.fieldsInSection('APPLICANT_DETAILS')
  );

  governmentIdFields = computed(() =>
    this.fieldsInSection('GOVERNMENT_ID')
  );

  travelFields = computed(() =>
    this.fieldsInSection('TRAVEL_DETAILS')
  );

  otherFields = computed(() =>
    (this.form()?.fields ?? []).filter(
      field =>
        !(APPLICANT_FIELDS as readonly string[]).includes(
          this.canonicalFieldName(field.fieldName)
        ) &&
        !(this.type()?.toUpperCase() === 'TRAVEL' &&
          this.canonicalFieldName(field.fieldName) === 'travellers')
    )
  );

  idExample = computed(() =>
    this.idTypes().find(
      t => t.code === this.a.identityType
    )?.example ?? null
  );

  constructor() {
    const qp = this.route.snapshot.queryParamMap;

    this.token = qp.get('token');

    const routeType =
      this.route.snapshot.paramMap.get('type') ?? qp.get('type');

    this.api.publicCountries().subscribe({
      next: countries => {
        this.countries.set(countries);

        const india = countries.find(
          country => country.code.toUpperCase() === 'IN'
        );

        if (india?.callingCode) {
          this.phoneCallingCode = india.callingCode;
        }

        this.syncCountrySelections();

        if (this.a.identityCountry) {
          this.refreshIdTypes();
        }
      },
      error: e => {
        console.error('Unable to load countries:', e);
      }
    });

    if (this.token) {
      this.api.formLink(this.token).subscribe({
        next: link => {
          this.link.set(link);
          this.applyPrefill(link);
          this.loadForm(link.insuranceType);
        },
        error: e =>
          this.fail(e, 'This link is not valid or has expired.')
      });
    } else if (routeType) {
      this.loadForm(routeType);
    } else {
      this.api.publicInsuranceTypes().subscribe({
        next: types => {
          this.types.set(types);
          this.loading.set(false);
        },
        error: e => this.fail(e)
      });
    }
  }

  // ------------------------------------------------------------
  // INPUT CHARACTER RESTRICTIONS
  // ------------------------------------------------------------

  private selectedIdentityTypeKind(): 'AADHAAR' | 'PASSPORT' | null {
    const selected = this.idTypes().find(
      t => t.code === this.a.identityType
    );

    const identity =
      `${selected?.code ?? ''} ${selected?.label ?? ''}`.toUpperCase();

    if (
      identity.includes('AADHAAR') ||
      identity.includes('ADHAAR')
    ) {
      return 'AADHAAR';
    }

    if (identity.includes('PASSPORT')) {
      return 'PASSPORT';
    }

    return null;
  }

  private sanitizeAadhaar(value: string): string {
    return String(value ?? '')
      .replace(/\D/g, '')
      .slice(0, 12);
  }

  private sanitizePassport(value: string): string {
    const input = String(value ?? '').toUpperCase();

    if (!input) {
      return '';
    }

    const firstCharacter = input.charAt(0);

    if (!/^[A-Z]$/.test(firstCharacter)) {
      return '';
    }

    const digits = input
      .slice(1)
      .replace(/\D/g, '')
      .slice(0, 7);

    return firstCharacter + digits;
  }

  onIdentityNumberKeydown(event: KeyboardEvent): void {
    const allowedKeys = [
      'Backspace',
      'Delete',
      'Tab',
      'Enter',
      'Escape',
      'ArrowLeft',
      'ArrowRight',
      'ArrowUp',
      'ArrowDown',
      'Home',
      'End'
    ];

    if (allowedKeys.includes(event.key)) {
      return;
    }

    if (event.ctrlKey || event.metaKey || event.altKey) {
      return;
    }

    if (event.key.length !== 1) {
      return;
    }

    const input = event.target as HTMLInputElement;

    const start = input.selectionStart ?? input.value.length;
    const end = input.selectionEnd ?? start;

    const updatedValue =
      input.value.slice(0, start) +
      event.key +
      input.value.slice(end);

    const identityKind = this.selectedIdentityTypeKind();

    if (identityKind === 'AADHAAR') {
      if (!/^\d{0,12}$/.test(updatedValue)) {
        event.preventDefault();
      }

      return;
    }

    if (identityKind === 'PASSPORT') {
      if (!/^[A-Za-z]\d{0,7}$/.test(updatedValue)) {
        event.preventDefault();
      }

      return;
    }

    if (!/^[A-Za-z0-9]*$/.test(updatedValue)) {
      event.preventDefault();
    }
  }

  onPassportKeydown(event: KeyboardEvent): void {
    const allowedKeys = [
      'Backspace',
      'Delete',
      'Tab',
      'Enter',
      'Escape',
      'ArrowLeft',
      'ArrowRight',
      'ArrowUp',
      'ArrowDown',
      'Home',
      'End'
    ];

    if (allowedKeys.includes(event.key)) {
      return;
    }

    if (event.ctrlKey || event.metaKey || event.altKey) {
      return;
    }

    if (event.key.length !== 1) {
      return;
    }

    const input = event.target as HTMLInputElement;

    const start = input.selectionStart ?? input.value.length;
    const end = input.selectionEnd ?? start;

    const updatedValue =
      input.value.slice(0, start) +
      event.key +
      input.value.slice(end);

    if (!/^[A-Za-z]\d{0,7}$/.test(updatedValue)) {
      event.preventDefault();
    }
  }

  private sanitizeInput(
    fieldName: string,
    value: string | null
  ): string | null {
    if (value === null || value === undefined) {
      return null;
    }

    const field = this.canonicalFieldName(fieldName);

    switch (field) {
      case 'name': {
        const cleaned = value.replace(/[^A-Za-z ]/g, '');

        return cleaned
          ? cleaned.charAt(0).toUpperCase() + cleaned.slice(1)
          : '';
      }

      case 'nationality':
        return value.replace(/[^A-Za-z ]/g, '');

      case 'email':
        return value
          .toLowerCase()
          .replace(/[^a-z0-9@._+-]/g, '');

      case 'phone':
        return value.replace(/\D/g, '').slice(0, 10);

      case 'identityNumber': {
        const identityKind = this.selectedIdentityTypeKind();

        if (identityKind === 'AADHAAR') {
          return this.sanitizeAadhaar(value);
        }

        if (identityKind === 'PASSPORT') {
          return this.sanitizePassport(value);
        }

        return value.toUpperCase().replace(/[^A-Z0-9]/g, '');
      }

      case 'passportNumber':
        return this.sanitizePassport(value);

      default:
        return value;
    }
  }

  // ------------------------------------------------------------
  // INPUT HANDLERS
  // ------------------------------------------------------------

  onConfiguredFieldInput(
    event: Event,
    fieldName: string
  ): void {
    const input = event.target as HTMLInputElement;
    const canonical = this.canonicalFieldName(fieldName);

    const sanitized =
      this.sanitizeInput(fieldName, input.value) ?? '';

    input.value = sanitized;

    if (canonical === 'passportNumber') {
      this.values['passportNumber'] = sanitized;

      if (fieldName !== 'passportNumber') {
        delete this.values[fieldName];
      }

      return;
    }

    this.onConfiguredFieldChange(fieldName, sanitized);
  }

  onIdentityNumberInput(event: Event): void {
    const input = event.target as HTMLInputElement;

    const sanitized =
      this.sanitizeInput('identityNumber', input.value) ?? '';

    input.value = sanitized;
    this.a.identityNumber = sanitized;
  }

  onAlphabetKeydown(event: KeyboardEvent): void {
    const allowedKeys = [
      'Backspace',
      'Delete',
      'Tab',
      'Enter',
      'Escape',
      'ArrowLeft',
      'ArrowRight',
      'ArrowUp',
      'ArrowDown',
      'Home',
      'End'
    ];

    if (allowedKeys.includes(event.key)) {
      return;
    }

    if (event.ctrlKey || event.metaKey) {
      return;
    }

    if (/^[A-Za-z ]$/.test(event.key)) {
      return;
    }

    event.preventDefault();
  }

  isAlphabetField(fieldName: string): boolean {
    const canonical = this.canonicalFieldName(fieldName);

    return canonical === 'name' ||
           canonical === 'nationality';
  }

  onAlphabetInput(
    event: Event,
    fieldName: 'name' | 'nationality'
  ): void {
    const input = event.target as HTMLInputElement;

    const cursorPosition = input.selectionStart ?? input.value.length;

    const sanitized = this.sanitizeInput(
      fieldName,
      input.value
    ) ?? '';

    if (input.value !== sanitized) {
      input.value = sanitized;

      const newPosition = Math.min(
        cursorPosition,
        sanitized.length
      );

      input.setSelectionRange(newPosition, newPosition);
    }

    if (fieldName === 'name') {
      this.a.name = sanitized || null;
    } else {
      this.a.nationality = sanitized || null;
    }
  }

  onNameChange(value: string): void {
    this.a.name = this.sanitizeInput('name', value);
  }

  onEmailChange(value: string): void {
    this.a.email = this.sanitizeInput('email', value);
  }

  onNationalityChange(value: string): void {
    this.a.nationality = this.sanitizeInput('nationality', value);
  }

  onIdentityNumberChange(value: string): void {
    this.a.identityNumber =
      this.sanitizeInput('identityNumber', value);
  }

  onPassportNumberChange(value: string): void {
    this.setConfiguredFieldValue('passportNumber', value);
  }

  // ------------------------------------------------------------
  // PHONE HANDLING
  // ------------------------------------------------------------

  getCallingCode(country: PublicCountry): string {
    return String(country.callingCode ?? '').trim();
  }

  isPhoneNumberValid(): boolean {
    return /^\d{10}$/.test(String(this.a.phone ?? ''));
  }

  onPhoneNumberInput(event: Event): void {
    const input = event.target as HTMLInputElement;

    const sanitized = input.value
      .replace(/\D/g, '')
      .slice(0, 10);

    input.value = sanitized;
    this.a.phone = sanitized;

    this.onNewPhoneChange();
  }

  getInternationalPhone(): string {
    const enteredPhone = String(this.a.phone ?? '').trim();

    if (!enteredPhone || !/^\d{10}$/.test(enteredPhone)) {
      return '';
    }

    const callingCodeDigits =
      this.phoneCallingCode.replace(/\D/g, '');

    if (!callingCodeDigits) {
      return '';
    }

    return `+${callingCodeDigits}${enteredPhone}`;
  }

  onPhoneCallingCodeChange() {
    this.onNewPhoneChange();
  }

  private normalizeCountryCode(
    value: string | null | undefined
  ): string | null {
    if (
      value === null ||
      value === undefined ||
      String(value).trim() === ''
    ) {
      return null;
    }

    const countryValue = String(value).trim().toLowerCase();

    const matchedCountry = this.countries().find(country => {
      const countryCode = String(country.code ?? '').trim().toLowerCase();
      const countryName = String(country.name ?? '').trim().toLowerCase();

      return (
        countryCode === countryValue ||
        countryName === countryValue
      );
    });

    return matchedCountry?.code ?? null;
  }

  private syncCountrySelections() {
    const residenceCode = this.normalizeCountryCode(
      this.a.countryOfResidence
    );

    if (residenceCode) {
      this.a.countryOfResidence = residenceCode;
    }

    const identityCode = this.normalizeCountryCode(
      this.a.identityCountry
    );

    if (identityCode) {
      this.a.identityCountry = identityCode;
    }
  }

  private resetForNewCustomer() {
    const verifiedPhone = this.a.phone;

    this.a = {
      name: null,
      email: null,
      phone: verifiedPhone,
      dateOfBirth: null,
      gender: null,
      nationality: null,
      countryOfResidence: null,
      identityCountry: null,
      identityType: null,
      identityNumber: null
    };

    this.values = {};

    if (this.type()?.toUpperCase() === 'TRAVEL') {
      this.values['travellers'] = '1';
    }

    this.identityCheckRequired.set(false);
    this.identityDateOfBirth = '';
    this.identityLast4 = '';

    this.loadedExistingClient = false;
    this.idTypes.set([]);

    this.clearDropdownState();
    this.syncCountrySelections();
  }

  private clearDropdownState() {
    this.countrySearch = {};
    this.identityTypeSearch = '';
    this.openDropdown = null;

    this.activeCountryIndex = {};
    this.activeIdentityTypeIndex = 0;
  }

  onNewPhoneChange() {
    this.a.phone = this.sanitizeInput(
      'phone',
      this.a.phone
    );

    if (this.token) {
      return;
    }

    this.otpSent.set(false);
    this.otpMsg.set('');
    this.otpCode = '';

    this.challengeId.set(null);
    this.verificationToken.set(null);

    this.unlocked.set(false);
    this.identityCheckRequired.set(false);
    this.identityDateOfBirth = '';
    this.identityLast4 = '';

    if (this.loadedExistingClient) {
      this.a.name = null;
      this.a.email = null;
      this.a.dateOfBirth = null;
      this.a.gender = null;
      this.a.nationality = null;
      this.a.countryOfResidence = null;

      for (const field of this.configuredFields()) {
        if (
          this.isPersonalDetailsField(field.fieldName) &&
          !(PERSONAL as readonly string[]).includes(
            this.canonicalFieldName(field.fieldName)
          )
        ) {
          delete this.values[this.canonicalFieldName(field.fieldName)];
        }
      }

      this.loadedExistingClient = false;
    }

    this.refreshIdTypes();
  }

  // ------------------------------------------------------------
  // INSURANCE FORM
  // ------------------------------------------------------------

  pick(code: string) {
    this.unlocked.set(false);
    this.otpSent.set(false);
    this.otpMsg.set('');
    this.otpCode = '';

    this.challengeId.set(null);
    this.verificationToken.set(null);

    this.identityCheckRequired.set(false);
    this.identityDateOfBirth = '';
    this.identityLast4 = '';

    this.loadedExistingClient = false;

    this.a = {
      name: null,
      email: null,
      phone: null,
      dateOfBirth: null,
      gender: null,
      nationality: null,
      countryOfResidence: null,
      identityCountry: null,
      identityType: null,
      identityNumber: null
    };

    this.values = {};
    this.clearDropdownState();

    this.router.navigate(['/form', code]);

    this.loading.set(true);
    this.loadForm(code);
  }

  private loadForm(code: string) {
    this.type.set(code);

    this.api.publicForm(code).subscribe({
      next: form => {
        this.form.set(form);

        console.log('========== FORM API DEBUG ==========');
        console.log('Insurance type:', code);
        console.log('Complete form response:', form);

        console.table(
          (form.fields as any[]).map(field => ({
            fieldName: field.fieldName,
            displayLabel: field.displayLabel,
            section: field.section,
            sortOrder: field.sortOrder,
            isMandatory: field.isMandatory,
            dataType: field.dataType
          }))
        );

        console.log(
          'Government ID fields:',
          (form.fields as any[]).filter(field =>
            String(field.section ?? '').trim().toUpperCase() ===
            'GOVERNMENT_ID'
          )
        );

        console.log(
          'Travel fields:',
          (form.fields as any[]).filter(field =>
            String(field.section ?? '').trim().toUpperCase() ===
            'TRAVEL_DETAILS'
          )
        );

        if (
          code.toUpperCase() === 'TRAVEL' &&
          (
            this.values['travellers'] === undefined ||
            String(this.values['travellers']).trim() === ''
          )
        ) {
          this.values['travellers'] = '1';
        }

        this.loading.set(false);
        this.refreshIdTypes();
      },
      error: e => this.fail(e)
    });
  }

  // ------------------------------------------------------------
  // FORM-LINK PREFILL
  // ------------------------------------------------------------

  private applyPrefill(link: FormLink) {
    const client = link.client;

    if (client) {
      this.a.name = this.sanitizeInput('name', client.name ?? null);
      this.a.email = this.sanitizeInput('email', client.email ?? null);
      this.a.dateOfBirth = client.dateOfBirth ?? null;
      this.a.gender = this.normalizeGender(client.gender);
      this.a.nationality =
        this.sanitizeInput('nationality', client.nationality ?? null);
      this.a.countryOfResidence = client.countryOfResidence ?? null;

      this.a.phone = null;
    }

    for (const [key, value] of Object.entries(link.prefill ?? {})) {
      const canonical = this.canonicalFieldName(key);

      if (link.existingClient) {
        if (!this.isPersonalDetailsField(key)) {
          continue;
        }

        if (canonical === 'phone') {
          continue;
        }

        if (
          (APPLICANT_FIELDS as readonly string[]).includes(canonical)
        ) {
          (this.a as unknown as Record<string, string | null>)[canonical] =
            canonical === 'gender'
              ? this.normalizeGender(value)
              : this.sanitizeInput(key, value);
        } else {
          this.values[canonical] =
            this.sanitizeInput(key, value) ?? '';
        }

        continue;
      }

      if (this.isIdentityField(key)) {
        continue;
      }

      if (
        (PERSONAL as readonly string[]).includes(canonical)
      ) {
        if (canonical === 'phone') {
          continue;
        }

        (this.a as unknown as Record<string, string | null>)[canonical] =
          canonical === 'gender'
            ? this.normalizeGender(value)
            : this.sanitizeInput(key, value);
      } else {
        this.values[canonical] =
          this.sanitizeInput(key, value) ?? '';
      }
    }

    this.syncCountrySelections();
  }

  // ------------------------------------------------------------
  // CONFIGURED FIELD VALUE ACCESS
  // ------------------------------------------------------------

  getConfiguredFieldValue(fieldName: string): string | null {
    const canonical = this.canonicalFieldName(fieldName);

    const applicantValue = (this.a as unknown as Record<
      string,
      string | null
    >)[canonical];

    if (applicantValue !== undefined) {
      return applicantValue;
    }

    return this.values[canonical] ??
      this.values[fieldName] ??
      '';
  }

  setConfiguredFieldValue(fieldName: string, value: string | null) {
    const canonical = this.canonicalFieldName(fieldName);
    const sanitizedValue = this.sanitizeInput(fieldName, value);

    if (
      (APPLICANT_FIELDS as readonly string[]).includes(canonical)
    ) {
      (this.a as unknown as Record<string, string | null>)[canonical] =
        canonical === 'gender'
          ? this.normalizeGender(sanitizedValue)
          : sanitizedValue;

      return;
    }

    this.values[canonical] = sanitizedValue ?? '';

    if (fieldName !== canonical) {
      delete this.values[fieldName];
    }
  }

  isCountryField(fieldName: string): boolean {
    return [
      'countryOfResidence',
      'identityCountry',
      'passportCountry',
      'passportIssuingCountry',
      'originCountry',
      'departureCountry',
      'destinationCountry'
    ].includes(this.canonicalFieldName(fieldName));
  }

  isSearchableCountryField(fieldName: string): boolean {
    return (SEARCHABLE_COUNTRY_FIELDS as readonly string[])
      .includes(this.canonicalFieldName(fieldName));
  }

  isIdentityTypeField(fieldName: string): boolean {
    return this.canonicalFieldName(fieldName) === 'identityType';
  }

  isGenderField(fieldName: string): boolean {
    return this.canonicalFieldName(fieldName) === 'gender';
  }

  isPhoneField(fieldName: string): boolean {
    return this.canonicalFieldName(fieldName) === 'phone';
  }

  isIdentityNumberField(fieldName: string): boolean {
    return this.canonicalFieldName(fieldName) === 'identityNumber';
  }

  onConfiguredFieldChange(fieldName: string, value: string | null) {
    const canonical = this.canonicalFieldName(fieldName);

    if (canonical === 'identityCountry') {
      this.onIdCountry(value);
      return;
    }

    if (canonical === 'travelStartDate') {
      this.setConfiguredFieldValue(fieldName, value);

      const startDate = String(
        this.values['travelStartDate'] ?? ''
      ).trim();

      const endDate = String(
        this.values['travelEndDate'] ?? ''
      ).trim();

      if (
        startDate &&
        endDate &&
        endDate <= startDate
      ) {
        this.values['travelEndDate'] = '';
      }

      return;
    }

    this.setConfiguredFieldValue(fieldName, value);
  }

  // ------------------------------------------------------------
  // CUSTOM SEARCHABLE COUNTRY DROPDOWN
  // ------------------------------------------------------------

  private focusDropdownSearch(inputId: string): void {
    setTimeout(() => {
      const searchInput =
        document.getElementById(inputId) as HTMLInputElement | null;

      if (searchInput) {
        searchInput.focus();
        searchInput.select();
      }
    }, 0);
  }

  private scrollActiveOptionIntoView(): void {
    setTimeout(() => {
      const activeOption = document.querySelector(
        '.cf-dropdown-option-active'
      ) as HTMLElement | null;

      activeOption?.scrollIntoView({
        block: 'nearest',
        behavior: 'auto'
      });
    }, 0);
  }

  setCountrySearch(fieldName: string, value: string): void {
    this.countrySearch[fieldName] = value ?? '';
    this.activeCountryIndex[fieldName] = 0;
  }

  getCountrySearch(fieldName: string): string {
    return this.countrySearch[fieldName] ?? '';
  }

  toggleCountryDropdown(fieldName: string): void {
    const dropdownId = `country:${fieldName}`;

    if (this.openDropdown === dropdownId) {
      this.openDropdown = null;
      return;
    }

    this.openDropdown = dropdownId;
    this.countrySearch[fieldName] = '';
    this.activeCountryIndex[fieldName] = 0;

    this.focusDropdownSearch(`country-search-${fieldName}`);
  }

  isCountryDropdownOpen(fieldName: string): boolean {
    return this.openDropdown === `country:${fieldName}`;
  }

  filteredCountries(fieldName: string): PublicCountry[] {
    const search = this.getCountrySearch(fieldName)
      .trim()
      .toLowerCase();

    if (!search) {
      return this.countries();
    }

    return this.countries().filter(country =>
      String(country.name ?? '').toLowerCase().includes(search) ||
      String(country.code ?? '').toLowerCase().includes(search)
    );
  }

  countryInputValue(fieldName: string): string {
    const selectedCode = this.getConfiguredFieldValue(fieldName);

    return this.countries().find(country =>
      String(country.code ?? '').toUpperCase() ===
      String(selectedCode ?? '').toUpperCase()
    )?.name ?? '';
  }

  onCountrySearchChange(
    fieldName: string,
    value: string
  ): void {
    this.setCountrySearch(fieldName, value);
  }

  isCountryOptionActive(
    fieldName: string,
    index: number
  ): boolean {
    return (this.activeCountryIndex[fieldName] ?? 0) === index;
  }

  onCountryDropdownKeydown(
    event: KeyboardEvent,
    fieldName: string
  ): void {
    const countries = this.filteredCountries(fieldName);

    const isArrowDown =
      event.key === 'ArrowDown' ||
      event.key === 'Down' ||
      event.code === 'ArrowDown' ||
      event.keyCode === 40;

    const isArrowUp =
      event.key === 'ArrowUp' ||
      event.key === 'Up' ||
      event.code === 'ArrowUp' ||
      event.keyCode === 38;

    if (isArrowDown) {
      event.preventDefault();
      event.stopPropagation();

      if (!countries.length) {
        return;
      }

      const currentIndex =
        this.activeCountryIndex[fieldName] ?? 0;

      this.activeCountryIndex[fieldName] =
        Math.min(currentIndex + 1, countries.length - 1);

      this.scrollActiveOptionIntoView();
      return;
    }

    if (isArrowUp) {
      event.preventDefault();
      event.stopPropagation();

      if (!countries.length) {
        return;
      }

      const currentIndex =
        this.activeCountryIndex[fieldName] ?? 0;

      this.activeCountryIndex[fieldName] =
        Math.max(currentIndex - 1, 0);

      this.scrollActiveOptionIntoView();
      return;
    }

    if (event.key === 'Enter' || event.keyCode === 13) {
      event.preventDefault();
      event.stopPropagation();

      const index = this.activeCountryIndex[fieldName] ?? 0;
      const selectedCountry = countries[index];

      if (selectedCountry) {
        this.selectCountry(fieldName, selectedCountry);
      }

      return;
    }

    if (event.key === 'Escape' || event.keyCode === 27) {
      event.preventDefault();
      event.stopPropagation();
      this.openDropdown = null;
    }
  }

  selectCountry(
    fieldName: string,
    country: PublicCountry
  ): void {
    if (this.canonicalFieldName(fieldName) === 'identityCountry') {
      this.onIdCountry(country.code);
    } else {
      this.setConfiguredFieldValue(fieldName, country.code);
    }

    this.countrySearch[fieldName] = '';
    this.activeCountryIndex[fieldName] = 0;
    this.openDropdown = null;
  }

  // ------------------------------------------------------------
  // CUSTOM SEARCHABLE IDENTITY DOCUMENT TYPE DROPDOWN
  // ------------------------------------------------------------

  setIdentityTypeSearch(value: string): void {
    this.identityTypeSearch = value ?? '';
    this.activeIdentityTypeIndex = 0;
  }

  toggleIdentityTypeDropdown(): void {
    if (!this.a.identityCountry || this.busy()) {
      return;
    }

    if (this.openDropdown === 'identityType') {
      this.openDropdown = null;
      return;
    }

    this.openDropdown = 'identityType';
    this.identityTypeSearch = '';
    this.activeIdentityTypeIndex = 0;

    this.focusDropdownSearch('identity-type-search');
  }

  isIdentityTypeDropdownOpen(): boolean {
    return this.openDropdown === 'identityType';
  }

  filteredIdentityTypes(): PublicIdentityType[] {
    const search = this.identityTypeSearch.trim().toLowerCase();

    if (!search) {
      return this.idTypes();
    }

    return this.idTypes().filter(type =>
      String(type.label ?? '').toLowerCase().includes(search) ||
      String(type.code ?? '').toLowerCase().includes(search)
    );
  }

  identityTypeInputValue(): string {
    return this.idTypes().find(type =>
      type.code === this.a.identityType
    )?.label ?? '';
  }

  onIdentityTypeSearchChange(value: string): void {
    this.setIdentityTypeSearch(value);
  }

  isIdentityTypeOptionActive(index: number): boolean {
    return this.activeIdentityTypeIndex === index;
  }

  onIdentityTypeDropdownKeydown(event: KeyboardEvent): void {
    const types = this.filteredIdentityTypes();

    const isArrowDown =
      event.key === 'ArrowDown' ||
      event.key === 'Down' ||
      event.code === 'ArrowDown' ||
      event.keyCode === 40;

    const isArrowUp =
      event.key === 'ArrowUp' ||
      event.key === 'Up' ||
      event.code === 'ArrowUp' ||
      event.keyCode === 38;

    if (isArrowDown) {
      event.preventDefault();
      event.stopPropagation();

      if (!types.length) {
        return;
      }

      this.activeIdentityTypeIndex = Math.min(
        this.activeIdentityTypeIndex + 1,
        types.length - 1
      );

      this.scrollActiveOptionIntoView();
      return;
    }

    if (isArrowUp) {
      event.preventDefault();
      event.stopPropagation();

      if (!types.length) {
        return;
      }

      this.activeIdentityTypeIndex = Math.max(
        this.activeIdentityTypeIndex - 1,
        0
      );

      this.scrollActiveOptionIntoView();
      return;
    }

    if (event.key === 'Enter' || event.keyCode === 13) {
      event.preventDefault();
      event.stopPropagation();

      const selectedType =
        types[this.activeIdentityTypeIndex];

      if (selectedType) {
        this.selectIdentityType(selectedType);
      }

      return;
    }

    if (event.key === 'Escape' || event.keyCode === 27) {
      event.preventDefault();
      event.stopPropagation();
      this.openDropdown = null;
    }
  }

  selectIdentityType(type: PublicIdentityType): void {
    if (this.a.identityType !== type.code) {
      this.a.identityNumber = null;
    }

    this.a.identityType = type.code;
    this.identityTypeSearch = '';
    this.activeIdentityTypeIndex = 0;
    this.openDropdown = null;
  }

  // ------------------------------------------------------------
  // SEND PHONE OTP
  // ------------------------------------------------------------

  sendOtp() {
    this.busy.set(true);
    this.otpMsg.set('');
    this.error.set('');

    if (this.token) {
      this.api.sendOtp(this.token).subscribe({
        next: response => {
          this.otpSent.set(true);

          this.otpMsg.set(
            'Verification code sent to ' +
            response.phoneMasked +
            '.'
          );

          this.busy.set(false);
        },
        error: e => {
          this.otpMsg.set(this.displayErrorMessage(e));
          this.busy.set(false);
        }
      });

      return;
    }

    if (!this.isPhoneNumberValid()) {
      this.otpMsg.set(
        'Please enter a valid 10-digit mobile number.'
      );
      this.busy.set(false);
      return;
    }

    const phone = this.getInternationalPhone();

    if (!phone) {
      this.otpMsg.set('Please select a valid country calling code.');
      this.busy.set(false);
      return;
    }

    this.api.sendNewCustomerOtp(phone).subscribe({
      next: response => {
        this.challengeId.set(response.challengeId);
        this.otpSent.set(true);

        this.otpMsg.set(
          'Verification code sent to ' +
          response.phoneMasked +
          '.'
        );

        this.busy.set(false);
      },
      error: e => {
        this.otpMsg.set(this.displayErrorMessage(e));
        this.busy.set(false);
      }
    });
  }

  // ------------------------------------------------------------
  // VERIFY PHONE OTP
  // ------------------------------------------------------------

  verifyOtp() {
    const code = this.otpCode.trim();

    if (!/^\d{6}$/.test(code)) {
      this.otpMsg.set('Please enter the 6-digit verification code.');
      return;
    }

    this.busy.set(true);
    this.otpMsg.set('');

    // Personal form-link OTP flow remains unchanged.
    if (this.token) {
      this.api.verifyOtp(this.token, code).subscribe({
        next: response => {
          this.busy.set(false);

          if (response.verified) {
            this.unlocked.set(true);
            this.otpMsg.set('Phone verified successfully.');
          } else {
            this.otpMsg.set(
              response.message || 'Incorrect verification code.'
            );
          }
        },
        error: e => {
          this.otpMsg.set(this.displayErrorMessage(e));
          this.busy.set(false);
        }
      });

      return;
    }

    const challenge = this.challengeId();

    if (!challenge) {
      this.otpMsg.set('Please request a new verification code.');
      this.busy.set(false);
      return;
    }

    this.api.verifyNewCustomerOtp(challenge, code).subscribe({
      next: response => {
        this.busy.set(false);

        if (
          !response.verified ||
          !response.verificationToken
        ) {
          this.otpMsg.set(
            response.message || 'Incorrect verification code.'
          );
          return;
        }

        this.verificationToken.set(response.verificationToken);

        // Existing customer: require additional identity verification.
        if (response.requiresIdentityCheck) {
          this.identityCheckRequired.set(true);
          this.identityDateOfBirth = '';
          this.identityLast4 = '';
          this.unlocked.set(false);

          this.otpMsg.set(
            'Phone verified successfully. Please confirm your identity to continue.'
          );

          return;
        }

        // New customer: allow entry of personal details.
        if (response.newCustomerAllowed) {
          this.resetForNewCustomer();
          this.unlocked.set(true);

          this.otpMsg.set(
            'Phone verified successfully. Please enter your personal details.'
          );

          return;
        }

        this.unlocked.set(false);

        this.otpMsg.set(
          response.message ||
          'Unable to verify the customer. Please try again.'
        );
      },
      error: e => {
        this.otpMsg.set(this.displayErrorMessage(e));
        this.busy.set(false);
      }
    });
  }

  // ------------------------------------------------------------
  // EXISTING CUSTOMER IDENTITY INPUT
  // ------------------------------------------------------------

  onIdentityLast4Change(value: string): void {
    this.identityLast4 = String(value ?? '')
      .replace(/\D/g, '')
      .slice(0, 4);
  }

  // ------------------------------------------------------------
  // VERIFY EXISTING CUSTOMER IDENTITY
  // ------------------------------------------------------------

  verifyExistingCustomerIdentity(): void {
    const verificationToken = this.verificationToken();
    const dateOfBirth = String(
      this.identityDateOfBirth ?? ''
    ).trim();

    const identityLast4 = String(
      this.identityLast4 ?? ''
    ).replace(/\D/g, '');

    if (!verificationToken) {
      this.otpMsg.set(
        'Your phone verification has expired. Please verify your phone again.'
      );
      return;
    }

    if (!dateOfBirth || !this.isValidDateValue(dateOfBirth)) {
      this.otpMsg.set('Please enter a valid date of birth.');
      return;
    }

    if (dateOfBirth > this.maxDateOfBirth()) {
      this.otpMsg.set('Date of birth cannot be a future date.');
      return;
    }

    if (!/^\d{4}$/.test(identityLast4)) {
      this.otpMsg.set(
        'Please enter the last four digits of your identity number.'
      );
      return;
    }

    this.busy.set(true);
    this.otpMsg.set('');

    this.api.verifyExistingCustomerIdentity(
      verificationToken,
      dateOfBirth,
      identityLast4
    ).subscribe({
      next: response => {
        this.busy.set(false);

        if (!response.verified || !response.client) {
          this.unlocked.set(false);

          this.otpMsg.set(
            response.message ||
            'Identity verification failed. Please check your details and try again.'
          );

          return;
        }

        this.loadExistingClient(response.client);

        this.identityCheckRequired.set(false);
        this.unlocked.set(true);

        this.otpMsg.set(
          'Identity verified successfully. Your personal details have been loaded.'
        );
      },
      error: e => {
        this.busy.set(false);
        this.unlocked.set(false);
        this.otpMsg.set(this.displayErrorMessage(e));
      }
    });
  }

  // ------------------------------------------------------------
  // LOAD SELECTED CUSTOMER'S PERSONAL DETAILS
  // ------------------------------------------------------------

  private loadExistingClient(
    client: FormLinkClient | ExistingCustomerProfile
  ) {
    this.a.name = this.sanitizeInput('name', client.name ?? null);
    this.a.email = this.sanitizeInput('email', client.email ?? null);
    this.a.dateOfBirth = client.dateOfBirth ?? null;
    this.a.gender = this.normalizeGender(client.gender);
    this.a.nationality =
      this.sanitizeInput('nationality', client.nationality ?? null);
    this.a.countryOfResidence = client.countryOfResidence ?? null;

    this.a.identityCountry = null;
    this.a.identityType = null;
    this.a.identityNumber = null;

    for (const field of this.configuredFields()) {
      const fieldName = field.fieldName;
      const canonical = this.canonicalFieldName(fieldName);

      if (
        !this.isPersonalDetailsField(fieldName) ||
        (PERSONAL as readonly string[]).includes(canonical)
      ) {
        delete this.values[canonical];
      }
    }

    const clientData = client as unknown as Record<
      string,
      string | null | undefined
    >;

    for (const [key, value] of Object.entries(clientData)) {
      if (
        value === null ||
        value === undefined ||
        key === 'clientCode' ||
        key === 'phoneMasked' ||
        key === 'identityNumberMasked' ||
        key === 'identityCountry' ||
        key === 'identityType' ||
        key === 'identityNumber' ||
        key === 'phone'
      ) {
        continue;
      }

      if (!this.isPersonalDetailsField(key)) {
        continue;
      }

      const canonical = this.canonicalFieldName(key);

      if (
        (APPLICANT_FIELDS as readonly string[]).includes(canonical)
      ) {
        (this.a as unknown as Record<string, string | null>)[canonical] =
          canonical === 'gender'
            ? this.normalizeGender(value)
            : this.sanitizeInput(key, value);
      } else {
        this.values[canonical] =
          this.sanitizeInput(key, String(value)) ?? '';
      }
    }

    this.syncCountrySelections();

    this.loadedExistingClient = true;
    this.idTypes.set([]);

    this.clearDropdownState();
  }

  // ------------------------------------------------------------
  // IDENTITY DOCUMENT TYPES
  // ------------------------------------------------------------

  onIdCountry(code: string | null) {
    this.a.identityCountry = code;
    this.a.identityType = null;
    this.a.identityNumber = null;

    this.identityTypeSearch = '';
    this.activeIdentityTypeIndex = 0;
    this.openDropdown = null;

    this.refreshIdTypes();
  }

  private refreshIdTypes() {
    const countryCode = this.a.identityCountry;

    if (!countryCode) {
      this.idTypes.set([]);
      return;
    }

    this.idTypes.set([]);

    this.api.publicIdentityTypes(countryCode).subscribe({
      next: types => {
        if (this.a.identityCountry !== countryCode) {
          return;
        }

        this.idTypes.set(types);
      },
      error: () => {
        if (this.a.identityCountry === countryCode) {
          this.idTypes.set([]);
        }
      }
    });
  }

  inputType(type: string) {
    return type === 'DATE'
      ? 'date'
      : type === 'NUMBER'
        ? 'number'
        : type === 'EMAIL'
          ? 'email'
          : 'text';
  }

  // ------------------------------------------------------------
  // DOCUMENT NUMBER VALIDATION
  // ------------------------------------------------------------

  private validateDocumentNumbers(): boolean {
    const identityNumber = String(
      this.a.identityNumber ?? ''
    ).trim();

    const identityKind = this.selectedIdentityTypeKind();

    if (identityNumber) {
      if (
        identityKind === 'AADHAAR' &&
        !/^\d{12}$/.test(identityNumber)
      ) {
        this.error.set(
          'Aadhaar number must contain exactly 12 digits.'
        );
        return false;
      }

      if (
        identityKind === 'PASSPORT' &&
        !/^[A-Z]\d{7}$/.test(identityNumber)
      ) {
        this.error.set(
          'Passport number must contain one uppercase letter followed by 7 digits. Example: A1234567.'
        );
        return false;
      }
    }

    const passportNumber = String(
      this.getConfiguredFieldValue('passportNumber') ?? ''
    ).trim();

    if (
      passportNumber &&
      !/^[A-Z]\d{7}$/.test(passportNumber)
    ) {
      this.error.set(
        'Travel Passport Number must contain one uppercase letter followed by 7 digits. Example: B7654321.'
      );
      return false;
    }

    return true;
  }

  // ------------------------------------------------------------
  // TRAVEL DATE VALIDATION HELPERS
  // ------------------------------------------------------------

  minTravelEndDate(): string {
    const startDate = this.values['travelStartDate'];

    if (!startDate) {
      return '';
    }

    const match = String(startDate).match(
      /^(\d{4})-(\d{2})-(\d{2})$/
    );

    if (!match) {
      return '';
    }

    const year = Number(match[1]);
    const month = Number(match[2]);
    const day = Number(match[3]);

    const date = new Date(
      Date.UTC(year, month - 1, day)
    );

    if (
      date.getUTCFullYear() !== year ||
      date.getUTCMonth() !== month - 1 ||
      date.getUTCDate() !== day
    ) {
      return '';
    }

    date.setUTCDate(date.getUTCDate() + 1);

    return [
      date.getUTCFullYear(),
      String(date.getUTCMonth() + 1).padStart(2, '0'),
      String(date.getUTCDate()).padStart(2, '0')
    ].join('-');
  }

  isTravelEndDateInvalid(): boolean {
    const startDate = this.values['travelStartDate'];
    const endDate = this.values['travelEndDate'];

    if (!startDate || !endDate) {
      return false;
    }

    return endDate <= startDate;
  }

  // ------------------------------------------------------------
  // TRAVEL CONFIGURED-FIELD VALIDATION
  // ------------------------------------------------------------

  private validateTravelConfiguredFields(): boolean {
    for (const field of this.configuredFields()) {
      const fieldName = field.fieldName;
      let value = this.getConfiguredFieldValue(fieldName);

      const canonical = this.canonicalFieldName(fieldName);

      if (canonical === 'phone') {
        value = this.getInternationalPhone();
      }

      const enteredValue = String(value ?? '').trim();

      if (!enteredValue) {
        if (field.isMandatory) {
          this.error.set(
            `${field.displayLabel} is required. Please enter it before submitting.`
          );
          return false;
        }

        continue;
      }

      if (canonical === 'phone') {
        if (!this.isPhoneNumberValid()) {
          this.error.set(
            'Mobile number must contain exactly 10 digits.'
          );
          return false;
        }
      }

      if (
        canonical === 'passportNumber' &&
        !/^[A-Z]\d{7}$/.test(enteredValue)
      ) {
        this.error.set(
          'Passport Number must contain one uppercase letter followed by 7 digits. Example: A1234567.'
        );
        return false;
      }

      const dataType = String(field.dataType ?? '').toUpperCase();

      if (
        dataType.includes('EMAIL') &&
        !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(enteredValue)
      ) {
        this.error.set(`Please enter a valid ${field.displayLabel}.`);
        return false;
      }

      if (
        canonical !== 'phone' &&
        dataType.includes('PHONE')
      ) {
        const digits = enteredValue.replace(/\D/g, '');

        if (digits.length < 7 || digits.length > 15) {
          this.error.set(`Please enter a valid ${field.displayLabel}.`);
          return false;
        }
      }

      if (
        (dataType.includes('NUMBER') || dataType.includes('INTEGER')) &&
        !Number.isFinite(Number(enteredValue))
      ) {
        this.error.set(`Please enter a valid number for ${field.displayLabel}.`);
        return false;
      }

      if (dataType.includes('DATE')) {
        if (!this.isValidDateValue(enteredValue)) {
          this.error.set(
            `Please enter a valid date for ${field.displayLabel}.`
          );
          return false;
        }
      }

      const regex = field.validationRegex?.trim();

      if (regex) {
        try {
          const pattern = new RegExp(regex);

          if (!pattern.test(enteredValue)) {
            this.error.set(
              `Please enter ${field.displayLabel} in the correct format.`
            );
            return false;
          }
        } catch {
          this.error.set(
            `The validation rule for ${field.displayLabel} is incorrectly configured. Please contact the administrator.`
          );
          return false;
        }
      }
    }

    const startDate = String(
      this.values['travelStartDate'] ?? ''
    ).trim();

    const endDate = String(
      this.values['travelEndDate'] ?? ''
    ).trim();

    if (startDate && endDate && endDate <= startDate) {
      this.error.set(
        'Travel End Date must be at least one day after Travel Start Date.'
      );
      return false;
    }

    return true;
  }

  // ------------------------------------------------------------
  // SUBMIT QUOTATION FORM
  // ------------------------------------------------------------

  submit() {
    const code = this.type();

    if (!code) {
      return;
    }

    if (!this.unlocked()) {
      this.error.set(
        'Please complete phone verification before submitting.'
      );
      return;
    }

    this.busy.set(true);
    this.error.set('');

    if (!this.token && !this.isPhoneNumberValid()) {
      this.error.set(
        'Mobile number must contain exactly 10 digits.'
      );
      this.busy.set(false);
      return;
    }

    const submittedPhone = this.token
      ? this.a.phone
      : this.getInternationalPhone();

    if (!submittedPhone) {
      this.error.set('Please enter a valid mobile number.');
      this.busy.set(false);
      return;
    }

    if (!this.validateDateRestrictions()) {
      this.busy.set(false);
      return;
    }

    if (!this.validateDocumentNumbers()) {
      this.busy.set(false);
      return;
    }

    if (code.toUpperCase() === 'TRAVEL') {
      if (!this.validateTravelConfiguredFields()) {
        this.busy.set(false);
        return;
      }

      const rawTravellerCount = this.values['travellers'];

      const travellerCount = Number(
        rawTravellerCount === undefined ||
        rawTravellerCount === null ||
        String(rawTravellerCount).trim() === ''
          ? 1
          : rawTravellerCount
      );

      if (
        !Number.isInteger(travellerCount) ||
        travellerCount < 1 ||
        travellerCount > 20
      ) {
        this.error.set(
          'Please enter a valid number of travellers (1-20).'
        );

        this.busy.set(false);
        return;
      }

      const passportCountry = String(
        this.values['passportCountry'] ??
        this.values['passportIssuingCountry'] ??
        ''
      ).trim();

      const travelApplicant = {
        name: this.a.name,
        email: this.a.email,
        phone: submittedPhone,
        dateOfBirth: this.a.dateOfBirth,
        gender: this.a.gender,
        nationality: this.a.nationality,
        countryOfResidence: this.a.countryOfResidence,
        identityCountry: this.a.identityCountry,
        identityType: this.a.identityType,
        identityNumber: this.a.identityNumber,
        passportNumber: this.values['passportNumber'],
        passportCountry
      };

      const travelPayload = {
        applicant: travelApplicant,
        fields: { ...this.values },
        additionalTravellers: [],
        travellers: travellerCount,
        departureCountry:
          this.values['originCountry'] ??
          this.values['departureCountry'],
        destinationCountry: this.values['destinationCountry'],
        travelStartDate: this.values['travelStartDate'],
        travelEndDate: this.values['travelEndDate'],
        purposeOfTravel: this.values['purposeOfTravel'],

        ...(!this.token
          ? {
              verificationToken:
                this.verificationToken() ?? undefined
            }
          : {})
      };

      this.api.submitQuotationForm(
        travelPayload,
        this.token
      ).subscribe({
        next: response => {
          this.result.set(
            this.normalizeSubmissionResponse(response)
          );
          this.busy.set(false);
        },
        error: e => {
          this.error.set(this.displayErrorMessage(e));
          this.busy.set(false);
        }
      });

      return;
    }

    const applicant = {
      ...this.a,
      phone: submittedPhone
    };

    const payload = {
      insuranceType: code,
      applicant,
      fields: this.values,

      ...(!this.token
        ? {
            verificationToken:
              this.verificationToken() ?? undefined
          }
        : {})
    };

    this.api.submitForm(
      code,
      this.token,
      payload
    ).subscribe({
      next: response => {
        this.result.set(
          this.normalizeSubmissionResponse(response)
        );
        this.busy.set(false);
      },
      error: e => {
        this.error.set(this.displayErrorMessage(e));
        this.busy.set(false);
      }
    });
  }

  // ------------------------------------------------------------
  // CLEAN QUOTATION RESULT MESSAGE
  // ------------------------------------------------------------

  private normalizeSubmissionResponse(
    response: SubmissionResult
  ): SubmissionResult {

    if (response.status !== 'QUOTATION_SENT') {
      return {
        ...response,
        message:
          'Your quotation was created, but the email could not be sent. Our team will send it to you.'
      };
    }

    return response;
  }

  // ------------------------------------------------------------
  // ERROR HANDLING
  // ------------------------------------------------------------

  private displayErrorMessage(
    error: unknown,
    fallback?: string
  ): string {
    const rawMessage = errorMessage(error, fallback);
    let message = String(rawMessage ?? '').trim();

    message = message.replace(
      /&#x([0-9a-f]+);/gi,
      (_match, hex: string) => {
        const codePoint = Number.parseInt(hex, 16);
        return Number.isFinite(codePoint)
          ? String.fromCodePoint(codePoint)
          : '';
      }
    );

    message = message.replace(
      /&#(\d+);/g,
      (_match, decimal: string) => {
        const codePoint = Number.parseInt(decimal, 10);
        return Number.isFinite(codePoint)
          ? String.fromCodePoint(codePoint)
          : '';
      }
    );

    message = message
      .replace(/&nbsp;/gi, ' ')
      .replace(/&amp;/gi, '&')
      .replace(/&lt;/gi, '<')
      .replace(/&gt;/gi, '>')
      .replace(/&quot;/gi, '"')
      .replace(/&#39;|&apos;/gi, "'");

    message = message
      .replace(/\*\*!?\*\*/g, '')
      .replace(/\*\*([^*]+)\*\*/g, '$1')
      .replace(/\*([^*]+)\*/g, '$1')
      .replace(/\*{1,2}/g, '');

    message = message
      .replace(/\s+/g, ' ')
      .replace(/^\s*[!]+\s*(?=[A-Za-z])/g, '')
      .trim();

    return message || fallback || 'Something went wrong. Please try again.';
  }

  private fail(e: unknown, fallback?: string) {
    this.error.set(this.displayErrorMessage(e, fallback));
    this.loading.set(false);
  }
}
