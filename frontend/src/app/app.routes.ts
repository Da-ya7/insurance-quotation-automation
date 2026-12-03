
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

import { authGuard, roleGuard } from './core/auth.guard';
import { QuotationResponse } from './quotation-response/quotation-response';

const ALL_ROLES = ['ADMIN', 'APPROVER', 'VIEWER', 'OPERATIONS'];

const ADMIN_APPROVER_OPERATIONS = [
  'ADMIN',
  'APPROVER',
  'OPERATIONS'
];

const ADMIN_APPROVER = ['ADMIN', 'APPROVER'];

const ADMIN_ONLY = ['ADMIN'];

export const routes: Routes = [

  // Login
  {
    path: '',
    redirectTo: 'login',
    pathMatch: 'full'
  },

  {
    path: 'login',
    component: Login
  },

  // Public pages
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

  // Main Layout
  {
    path: '',
    component: Layout,
    canActivate: [authGuard],

    children: [

      // Dashboard - All roles
      {
        path: 'dashboard',
        component: Dashboard,
        canActivate: [roleGuard],
        data: { roles: ALL_ROLES }
      },

      // Incoming Emails - Admin, Approver, Operations
      {
        path: 'incoming-emails',
        component: IncomingEmails,
        canActivate: [roleGuard],
        data: { roles: ADMIN_APPROVER_OPERATIONS }
      },

      // Quotation Requests - All roles
      {
        path: 'quotation-requests',
        component: Quotationrequest,
        canActivate: [roleGuard],
        data: { roles: ALL_ROLES }
      },

      // Clients - All roles
      {
        path: 'clients',
        component: Clients,
        canActivate: [roleGuard],
        data: { roles: ALL_ROLES }
      },

      // Quotations - All roles
      {
        path: 'quotations',
        component: Quotation,
        canActivate: [roleGuard],
        data: { roles: ALL_ROLES }
      },

      // Missing Information - Admin, Approver, Operations
      {
        path: 'missing-information',
        component: MissingInformation,
        canActivate: [roleGuard],
        data: { roles: ADMIN_APPROVER_OPERATIONS }
      },

      // Master Data - Admin only
      {
        path: 'master-data',
        component: MasterData,
        canActivate: [roleGuard],
        data: { roles: ADMIN_ONLY }
      },

      // Client Master - All roles
      {
        path: 'master-data/client-master',
        component: ClientMaster,
        canActivate: [roleGuard],
        data: { roles: ALL_ROLES }
      },

      // User Management - Admin and Approver
      {
        path: 'user-management',
        component: UserManagement,
        canActivate: [roleGuard],
        data: { roles: ADMIN_APPROVER }
      },

      // Reports - Admin, Approver, Operations
      {
        path: 'reports',
        component: Reports,
        canActivate: [roleGuard],
        data: { roles: ADMIN_APPROVER_OPERATIONS }
      },

      // Settings - Admin only
      {
        path: 'settings',
        component: Settings,
        canActivate: [roleGuard],
        data: { roles: ADMIN_ONLY }
      }

    ]
  },

  // Unknown route
  {
    path: '**',
    redirectTo: 'dashboard'
  }

];
