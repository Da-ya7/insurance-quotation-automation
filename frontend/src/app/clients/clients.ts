
import { ChangeDetectorRef, Component, OnInit, inject } from '@angular/core';
import { CommonModule, Location } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import {
  ApiService,
  ClientDto,
  ClientUpdate,
  ClientVersionDto,
  CountryDto,
  IdentityTypeDto
} from '../core/api.service';
import { avatarColor, initials, shortDate, statusLabel } from '../core/format';
import { errorMessage } from '../core/http-error';
import { goBackOrHome } from '../core/nav';
import { ClientAvatarComponent } from '../shared/client-avatar/client-avatar.component';

interface EditForm {
  name: string;
  email: string;
  phone: string;
  dateOfBirth: string;
  gender: string;
  nationality: string;
  countryOfResidence: string;
  identityCountry: string;
  identityType: string;
  identityNumber: string;
}

@Component({
  selector: 'app-clients',
  standalone: true,
  imports: [CommonModule, FormsModule, ClientAvatarComponent],
  templateUrl: './clients.html',
  styleUrl: './clients.css'
})
export class Clients implements OnInit {

  private api = inject(ApiService);
  private cdr = inject(ChangeDetectorRef);
  private router = inject(Router);
  private route = inject(ActivatedRoute);
  private location = inject(Location);

  clients: ClientDto[] = [];
  searchText = '';
  loading = true;
  errorMessage = '';

  // AUTOCOMPLETE SEARCH
  showSearchSuggestions = false;

  // PAGINATION
  readonly pageSize = 5;
  currentPage = 0;

  // CLIENT DETAILS POPUP
  selected: ClientDto | null = null;
  versions: ClientVersionDto[] = [];
  detailError = '';
  detailLoading = false;

  // EDIT
  editing = false;
  saving = false;
  editError = '';
  editOk = '';

  form: EditForm = this.emptyForm();
  countries: CountryDto[] = [];
  identityTypes: IdentityTypeDto[] = [];

  readonly initials = initials;
  readonly avatarColor = avatarColor;
  readonly shortDate = shortDate;
  readonly statusLabel = statusLabel;

  ngOnInit(): void {
    this.load();
  }

  // --------------------------------------------------------------
  // LOAD CLIENTS
  // --------------------------------------------------------------

  load(): void {
    this.loading = true;
    this.errorMessage = '';

    this.api.clients().subscribe({
      next: data => {
        this.clients = data;
        this.loading = false;

        // Keep selected client synchronized after refresh.
        if (this.selected) {
          const refreshedClient =
            data.find(c => c.id === this.selected!.id);

          if (refreshedClient) {
            this.selected = refreshedClient;
          }
        }

        // Keep current page valid.
        this.adjustPage();

        // Open a client if an ID is provided in the URL.
        const id = Number(
          this.route.snapshot.queryParamMap.get('id')
        );

        if (!this.selected && id) {
          const client = data.find(x => x.id === id);

          if (client) {
            this.select(client);
          }
        }

        this.cdr.markForCheck();
      },

      error: err => {
        this.errorMessage = errorMessage(
          err,
          'Could not load clients.'
        );

        this.loading = false;
        this.cdr.markForCheck();
      }
    });
  }

  // --------------------------------------------------------------
  // SEARCH
  // --------------------------------------------------------------

  get filteredClients(): ClientDto[] {
    const q = this.searchText.trim().toLowerCase();

    return this.clients.filter(c =>
      !q ||
      (c.name ?? '').toLowerCase().includes(q) ||
      (c.clientCode ?? '').toLowerCase().includes(q) ||
      (c.email ?? '').toLowerCase().includes(q) ||
      (c.phone ?? '').toLowerCase().includes(q)
    );
  }

  // AUTOCOMPLETE SUGGESTIONS
  get searchSuggestions(): string[] {
    const q = this.searchText.trim().toLowerCase();

    if (!q) {
      return [];
    }

    const values = this.clients.flatMap(c => [
      c.name ?? '',
      c.clientCode ?? '',
      c.email ?? '',
      c.phone ?? ''
    ]);

    return [...new Set(
      values
        .filter(value =>
          value.toLowerCase().startsWith(q)
        )
        .filter(value => value.trim() !== '')
    )].slice(0, 10);
  }

  // Called whenever the user types.
  onSearchInput(): void {
    this.currentPage = 0;
    this.showSearchSuggestions = true;
  }

  // Select an autocomplete suggestion.
  selectSearchSuggestion(suggestion: string): void {
    this.searchText = suggestion;
    this.currentPage = 0;
    this.showSearchSuggestions = false;
  }

  // Hide suggestions when the search box loses focus.
  hideSearchSuggestions(): void {
    this.showSearchSuggestions = false;
  }

  onSearchChange(): void {
    this.currentPage = 0;
  }

  // --------------------------------------------------------------
  // PAGINATION
  // --------------------------------------------------------------

  get paginatedClients(): ClientDto[] {
    const start = this.currentPage * this.pageSize;

    return this.filteredClients.slice(
      start,
      start + this.pageSize
    );
  }

  get totalPages(): number {
    return Math.ceil(
      this.filteredClients.length / this.pageSize
    );
  }

  get showingFrom(): number {
    if (this.filteredClients.length === 0) {
      return 0;
    }

    return this.currentPage * this.pageSize + 1;
  }

  get showingTo(): number {
    return Math.min(
      (this.currentPage + 1) * this.pageSize,
      this.filteredClients.length
    );
  }

  previousPage(): void {
    if (this.currentPage > 0) {
      this.currentPage--;
    }
  }

  nextPage(): void {
    if (this.currentPage < this.totalPages - 1) {
      this.currentPage++;
    }
  }

  private adjustPage(): void {
    const lastPage = Math.max(0, this.totalPages - 1);

    if (this.currentPage > lastPage) {
      this.currentPage = lastPage;
    }
  }

  // --------------------------------------------------------------
  // OPEN CLIENT DETAILS POPUP
  // --------------------------------------------------------------

  select(c: ClientDto): void {

    // Open the popup immediately using the selected row.
    this.selected = c;

    this.versions = [];
    this.detailError = '';
    this.detailLoading = true;

    this.editing = false;
    this.saving = false;
    this.editError = '';
    this.editOk = '';

    this.form = this.emptyForm();

    this.cdr.markForCheck();

    // Load complete client information.
    this.api.client(c.id).subscribe({
      next: full => {

        // Prevent an older request replacing another client's details.
        if (this.selected?.id === c.id) {
          this.selected = full;
          this.cdr.markForCheck();
        }
      },

      error: err => {
        if (this.selected?.id === c.id) {
          this.detailError = errorMessage(
            err,
            'Could not load complete client details.'
          );

          this.detailLoading = false;
          this.cdr.markForCheck();
        }
      }
    });

    // Load version history.
    this.loadVersions(c.id);

    // Smooth-scroll to the currently selected client popup.
    setTimeout(() => {
      if (this.selected?.id === c.id) {
        document
          .getElementById('client-detail')
          ?.scrollIntoView({ behavior: 'smooth' });
      }
    }, 100);
  }

  // --------------------------------------------------------------
  // CLOSE CLIENT DETAILS POPUP
  // --------------------------------------------------------------

  closeDetail(): void {
    this.selected = null;

    this.versions = [];
    this.detailError = '';
    this.detailLoading = false;

    this.editing = false;
    this.saving = false;
    this.editError = '';
    this.editOk = '';

    this.form = this.emptyForm();

    this.cdr.markForCheck();
  }

  // --------------------------------------------------------------
  // CLIENT VERSION HISTORY
  // --------------------------------------------------------------

  private loadVersions(id: number): void {

    this.api.clientVersions(id).subscribe({
      next: v => {

        // Only update the currently opened client.
        if (this.selected?.id !== id) {
          return;
        }

        // Newest version first.
        this.versions = [...v].sort(
          (a, b) => b.versionNo - a.versionNo
        );

        this.detailLoading = false;

        this.cdr.markForCheck();
      },

      error: err => {

        if (this.selected?.id !== id) {
          return;
        }

        this.detailLoading = false;

        this.detailError = errorMessage(
          err,
          'Could not load version history.'
        );

        this.cdr.markForCheck();
      }
    });
  }

  // --------------------------------------------------------------
  // EDIT FORM
  // --------------------------------------------------------------

  private emptyForm(): EditForm {
    return {
      name: '',
      email: '',
      phone: '',
      dateOfBirth: '',
      gender: '',
      nationality: '',
      countryOfResidence: '',
      identityCountry: '',
      identityType: '',
      identityNumber: ''
    };
  }

  private formFrom(c: ClientDto): EditForm {
    return {
      name: c.name ?? '',
      email: c.email ?? '',
      phone: c.phone ?? '',
      dateOfBirth: c.dateOfBirth ?? '',
      gender: c.gender ?? '',
      nationality: c.nationality ?? '',
      countryOfResidence: c.countryOfResidence ?? '',
      identityCountry: c.identityCountry ?? '',
      identityType: c.identityType ?? '',
      identityNumber: ''
    };
  }

  startEdit(): void {
    if (!this.selected) {
      return;
    }

    this.form = this.formFrom(this.selected);

    this.editing = true;
    this.editError = '';
    this.editOk = '';

    if (this.countries.length === 0) {
      this.api.countries().subscribe({
        next: c => {
          this.countries = c;
          this.cdr.markForCheck();
        },

        error: () => {
          // Country list remains empty if the request fails.
        }
      });
    }

    this.loadIdentityTypes();
  }

  cancelEdit(): void {
    this.editing = false;
    this.editError = '';
    this.cdr.markForCheck();
  }

  loadIdentityTypes(resetType = false): void {

    if (resetType) {
      this.form.identityType = '';
    }

    if (!this.form.identityCountry) {
      this.identityTypes = [];
      return;
    }

    this.api.identityTypes(
      this.form.identityCountry
    ).subscribe({
      next: t => {
        this.identityTypes = t;
        this.cdr.markForCheck();
      },

      error: () => {
        this.identityTypes = [];
        this.cdr.markForCheck();
      }
    });
  }

  // --------------------------------------------------------------
  // DETECT CHANGED FIELDS
  // --------------------------------------------------------------

  private changes(): ClientUpdate {

    const c = this.selected!;
    const f = this.form;

    const body: ClientUpdate = {};

    const cmp: [keyof ClientUpdate, string, string | null][] = [
      ['name', f.name, c.name],
      ['email', f.email, c.email],
      ['phone', f.phone, c.phone],
      ['dateOfBirth', f.dateOfBirth, c.dateOfBirth],
      ['gender', f.gender, c.gender],
      ['nationality', f.nationality, c.nationality],
      ['countryOfResidence', f.countryOfResidence, c.countryOfResidence],
      ['identityCountry', f.identityCountry, c.identityCountry],
      ['identityType', f.identityType, c.identityType]
    ];

    for (const [key, value, old] of cmp) {

      const v = value.trim();

      if (v !== '' && v !== (old ?? '')) {
        body[key] = v;
      }
    }

    // Identity number is write-only.
    if (f.identityNumber.trim()) {
      body.identityNumber = f.identityNumber.trim();
    }

    return body;
  }

  // --------------------------------------------------------------
  // SAVE CLIENT
  // --------------------------------------------------------------

  save(): void {

    if (!this.selected) {
      return;
    }

    const body = this.changes();

    if (Object.keys(body).length === 0) {
      this.editError = 'Nothing has changed.';
      return;
    }

    this.saving = true;
    this.editError = '';
    this.editOk = '';

    const id = this.selected.id;

    this.api.updateClient(id, body).subscribe({

      next: updated => {

        this.saving = false;
        this.editing = false;
        this.editOk = 'Client updated.';

        this.selected = updated;

        this.clients = this.clients.map(c =>
          c.id === updated.id ? updated : c
        );

        this.adjustPage();

        // Refresh version history after updating.
        this.loadVersions(id);

        this.cdr.markForCheck();
      },

      error: err => {

        this.saving = false;

        this.editError = errorMessage(
          err,
          'Could not save the client.'
        );

        this.cdr.markForCheck();
      }
    });
  }

  // --------------------------------------------------------------
  // NAVIGATION
  // --------------------------------------------------------------

  goBack(): void {
    goBackOrHome(this.location, this.router);
  }
}
