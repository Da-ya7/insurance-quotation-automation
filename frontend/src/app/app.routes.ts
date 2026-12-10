
  import { Routes } from '@angular/router';

  import { Login } from './login/login';
  import { Layout } from './layout/layout';
  import { Dashboard } from './dashboard/dashboard';

  import { Clients } from './clients/clients';
  import { IncomingEmails } from './incoming-emails/incoming-emails';

  import { Quotationrequest } from './quotationrequest/quotationrequest';
  import { Quotation } from './quotation/quotation';

  import { MissingInformation } from './missing-information/missing-information';

  import { Reports } from './reports/reports';
  import { Settings } from './settings/settings';
  import { ClientQuotation } from './client-quotation/client-quotation';
  import { ClientForm } from './client-form/client-form';
  import { MasterData } from './master-data/master-data';
  import { ClientMaster } from './master-data/client-master/client-master';

  import { UserManagement } from './user-management/user-management';
  import { ViewerUserManagement } from './viewer-user-management/viewer-user-management';

  import { authGuard, roleGuard } from './core/auth.guard';
  import { QuotationResponse } from './quotation-response/quotation-response';

  // ============================================================
  // ROLE DEFINITIONS
  // ============================================================

  const ALL_ROLES = [
    'ADMIN',
    'VIEWER'
  ];

  const ADMIN_ONLY = [
    'ADMIN'
  ];

  const VIEWER_ONLY = [
    'VIEWER'
  ];

  // ============================================================
  // ROUTES
  // ============================================================

  export const routes: Routes = [

    // ==========================================================
    // DEFAULT ROUTE
    // ==========================================================

    {
      path: '',
      redirectTo: 'login',
      pathMatch: 'full'
    },

    // ==========================================================
    // LOGIN
    // ==========================================================

    {
      path: 'login',
      component: Login
    },

    // ==========================================================
    // PUBLIC PAGES (NO LOGIN REQUIRED)
    // ==========================================================

    {
      path: 'client-quotation',
      component: ClientQuotation
    },

    {
      path: 'form',
      component: ClientForm
    },

    {
      path: 'form/:type',
      component: ClientForm
    },

    {
      path: 'quotation-response/:token',
      component: QuotationResponse
    },

    // ==========================================================
    // MAIN APPLICATION LAYOUT
    // ==========================================================

    {
      path: '',
      component: Layout,
      canActivate: [authGuard],

      children: [

        // ------------------------------------------------------
        // DASHBOARD - ADMIN AND VIEWER
        // ------------------------------------------------------

        {
          path: 'dashboard',
          component: Dashboard,
          canActivate: [roleGuard],
          data: { roles: ALL_ROLES }
        },

        // ------------------------------------------------------
        // INCOMING EMAILS - ADMIN ONLY
        // ------------------------------------------------------

        {
          path: 'incoming-emails',
          component: IncomingEmails,
          canActivate: [roleGuard],
          data: { roles: ADMIN_ONLY }
        },

        // ------------------------------------------------------
        // QUOTATION REQUESTS - ADMIN AND VIEWER
        // ------------------------------------------------------

        {
          path: 'quotation-requests',
          component: Quotationrequest,
          canActivate: [roleGuard],
          data: { roles: ALL_ROLES }
        },

        // ------------------------------------------------------
        // CLIENTS - ADMIN AND VIEWER
        // ------------------------------------------------------

        {
          path: 'clients',
          component: Clients,
          canActivate: [roleGuard],
          data: { roles: ALL_ROLES }
        },

        // ------------------------------------------------------
        // QUOTATIONS - ADMIN AND VIEWER
        // ------------------------------------------------------

        {
          path: 'quotations',
          component: Quotation,
          canActivate: [roleGuard],
          data: { roles: ALL_ROLES }
        },

        // ------------------------------------------------------
        // MISSING INFORMATION - ADMIN ONLY
        // ------------------------------------------------------

        {
          path: 'missing-information',
          component: MissingInformation,
          canActivate: [roleGuard],
          data: { roles: ADMIN_ONLY }
        },

        // ------------------------------------------------------
        // MASTER DATA - ADMIN ONLY
        // ------------------------------------------------------

        {
          path: 'master-data',
          component: MasterData,
          canActivate: [roleGuard],
          data: { roles: ADMIN_ONLY }
        },

        // ------------------------------------------------------
        // CLIENT MASTER - ADMIN AND VIEWER
        // ------------------------------------------------------

        {
          path: 'master-data/client-master',
          component: ClientMaster,
          canActivate: [roleGuard],
          data: { roles: ALL_ROLES }
        },

        // ------------------------------------------------------
        // ADMIN USER MANAGEMENT - ADMIN ONLY
        // ------------------------------------------------------

        {
          path: 'user-management',
          component: UserManagement,
          canActivate: [roleGuard],
          data: { roles: ADMIN_ONLY }
        },

        // ------------------------------------------------------
        // VIEWER USER MANAGEMENT - VIEWER ONLY
        // ------------------------------------------------------

        {
          path: 'viewer-user-management',
          component: ViewerUserManagement,
          canActivate: [roleGuard],
          data: { roles: VIEWER_ONLY }
        },

        // ------------------------------------------------------
        // REPORTS - ADMIN ONLY
        // ------------------------------------------------------

        {
          path: 'reports',
          component: Reports,
          canActivate: [roleGuard],
          data: { roles: ADMIN_ONLY }
        },

        // ------------------------------------------------------
        // SETTINGS - ADMIN ONLY
        // ------------------------------------------------------

        {
          path: 'settings',
          component: Settings,
          canActivate: [roleGuard],
          data: { roles: ADMIN_ONLY }
        }

      ]
    },

    // ==========================================================
    // UNKNOWN ROUTE
    // ==========================================================

    {
      path: '**',
      redirectTo: 'dashboard'
    }

  ];
