import { API_BASE_URL, Constants } from './constant';

const WS_BASE_URL = API_BASE_URL
  .replace(/\/api\/?$/i, '')
  .replace(/^https:/i, 'wss:')
  .replace(/^http:/i, 'ws:');

export const RestUrl = {
  API_BASE_URL: API_BASE_URL,
  WS_URL: `${WS_BASE_URL}${Constants.WEBSOCKET.PATH}`,

  USERS: '/users',
  USERS_MY_TEAM: '/users/my-team',
  USERS_MY_TEAM_NOTIF_PREFS: (memberId: number | string) => `/users/my-team/${memberId}/notification-prefs`,
  USERS_MANAGERS: '/users/managers',
  USER_THEME: '/users/theme',
  USER_VALIDATION: {
    CHECK_USERNAME: '/users/check-username',
    CHECK_EMAIL: '/users/check-email',
    CHECK_ROLE_NAME: '/roles/check-name'
  },
  ROLES: '/roles',
  PERMISSIONS: '/permissions',
  PERMISSIONS_ME: '/permissions/me',
  ROLES_PERMISSION_SUMMARY: '/permissions/roles/summary',
  ROLES_PERMISSION_MATRIX: '/permissions/roles/matrix',
  ROLE_PERMISSION_MATRIX: (roleId: number | string) => `/permissions/role/${roleId}/matrix`,
  ROLE_PERMISSIONS: (roleId: number | string) => `/permissions/role/${roleId}`,
  USER_PERMISSION_MATRIX: (userId: number | string) => `/permissions/user/${userId}/matrix`,
  USER_PERMISSIONS: (userId: number | string) => `/permissions/user/${userId}`,
  AUTH: {
    LOGIN: '/auth/login',
    VERIFY_OTP: '/auth/verify-otp',
    RESEND_OTP: '/auth/resend-otp',
    FORGOT_PASSWORD_REQUEST: '/auth/forgot-password/request',
    FORGOT_PASSWORD_VERIFY_OTP: '/auth/forgot-password/verify-otp',
    FORGOT_PASSWORD_RESEND_OTP: '/auth/forgot-password/resend-otp',
    FORGOT_PASSWORD_RESET: '/auth/forgot-password/reset'
  },
  PROJECTS: '/projects',
  PROJECTS_CONFIG: '/projects/config',
  PROJECTS_SUB_SITE_TIME_LIMITS: '/projects/sub-site-time-limits',
  PROJECT_CHECK_TENDER_ID: '/projects/check-tender-id',
  PROJECT_APPROVALS: (projectId: number | string) => `/projects/${projectId}/approvals`,
  APPROVAL_DETAIL: (id: number | string) => `/approvals/${id}`,
  NEW_TENDERS: '/new-tenders',
  NEW_TENDER_DETAIL: (id: number | string) => `/new-tenders/${id}`,
  NEW_TENDER_AWARD: (id: number | string) => `/new-tenders/${id}/award`,
  NEW_TENDER_EXPORT: '/new-tenders/export',
  NEW_TENDER_TEMPLATE: '/new-tenders/template',
  NEW_TENDER_IMPORT_PREVIEW: '/new-tenders/import/preview',
  NEW_TENDER_IMPORT_CONFIRM: '/new-tenders/import/confirm',
  NEW_TENDER_REMINDERS: '/new-tenders/submission-reminders',
  NEW_TENDER_ROLLBACK_PREVIEW: (projectId: number | string) => `/new-tenders/project/${projectId}/rollback-preview`,
  NEW_TENDER_ROLLBACK: (projectId: number | string) => `/new-tenders/project/${projectId}/rollback`,
  DEPOSITS: '/deposits',
  DEPOSITS_ALERTS: '/deposits/alerts',
  DEPOSITS_PROJECT: (projectId: number | string) => `/deposits/project/${projectId}`,
  PROJECT_LOCATIONS: (projectId: number | string) => `/projects/${projectId}/locations`,
  PROJECT_LOCATION_DETAIL: (projectId: number | string, locationId: number | string) => `/projects/${projectId}/locations/${locationId}`,
  PROJECT_LOCATION_COMPLETION: (projectId: number | string, locationId: number | string) => `/projects/${projectId}/locations/${locationId}/completion`,
  PROJECT_DOCUMENTS: (projectId: number | string) => `/projects/${projectId}/documents`,
  PROJECT_DOCUMENT_UPLOAD: (projectId: number | string) => `/projects/${projectId}/documents/upload`,
  PROJECT_DOCUMENT_DOWNLOAD: (documentId: number | string) => `/projects/documents/download/${documentId}`,
  PROJECT_DOCUMENT_DELETE: (documentId: number | string) => `/projects/documents/${documentId}`,
  RA_BILLS: {
    BASE: '/ra-bills',
    ACTIVE_PROJECTS: '/ra-bills/active-projects',
    DEFAULT_RATES: '/ra-bills/default-rates',
    BY_PROJECT: (projectId: number | string) => `/ra-bills/project/${projectId}`,
    NEXT_TEMPLATE: (projectId: number | string) => `/ra-bills/project/${projectId}/next-template`,
    DETAIL: (id: number | string) => `/ra-bills/${id}`,
    UPLOAD: (id: number | string) => `/ra-bills/${id}/upload`,
    DOWNLOAD: (id: number | string) => `/ra-bills/${id}/download`,
    FILE: (id: number | string) => `/ra-bills/${id}/file`
  },
  PROJECTS_EXCEL: {
    UPLOAD: '/projects/upload',
    HISTORY: '/projects/upload-history',
    TEMPLATE: '/projects/template',
    EXPORT: '/projects/export/excel'
  },
  NOTIFICATIONS: {
    BASE: '/notifications',
    UNREAD_COUNT: '/notifications/unread-count',
    READ_ALL: '/notifications/read-all',
    MODULE_RULES_META: '/notifications/module-rules/meta',
    READ_SINGLE: (id: number | string) => `/notifications/${id}/read`,
    UNREAD_SINGLE: (id: number | string) => `/notifications/${id}/unread`,
    ARCHIVE_SINGLE: (id: number | string) => `/notifications/${id}/archive`
  },
  TODOS: '/todos',
  TODOS_ASSIGNABLE_USERS: '/todos/assignable-users',
  TODO_STATUS: (id: number | string) => `/todos/${id}/status`,
  TODO_NEXT_TASK: (id: number | string) => `/todos/${id}/next-task`,
  TODO_UNLOCK: (id: number | string) => `/todos/${id}/unlock`,
  TODO_WORKFLOW_HISTORY: (workflowId: string) => `/todos/workflow/${encodeURIComponent(workflowId)}/history`,
  ACTIVITY_LOGS: {
    BASE: '/admin/activity-logs',
    FILTERS: '/admin/activity-logs/filters'
  },
  RAB_FDRS: {
    BASE: '/rab-fdrs',
    DETAIL: (id: number | string) => `/rab-fdrs/${id}`,
    RULES: '/rab-fdrs/rules',
    RULE_DETAIL: (id: number | string) => `/rab-fdrs/rules/${id}`
  },
  SYSTEM_ERROR_LOGS: `${API_BASE_URL}/admin/error-logs`,
  EMAIL_ADMIN: {
    CONFIG: '/admin/email/config',
    QUOTA: '/admin/email/quota',
    TEST: '/admin/email/test',
    TEMPLATES: '/admin/email/templates',
    TEMPLATE_DETAIL: (id: number | string) => `/admin/email/templates/${id}`,
    LOGS: '/admin/email/logs'
  },
  DB_BACKUP: {
    SUMMARY: '/admin/db-backup/summary',
    HISTORY: '/admin/db-backup/history',
    CONFIG: '/admin/db-backup/config',
    RUN_SCHEDULED_NOW: '/admin/db-backup/run-scheduled-now',
    DOWNLOAD: '/admin/db-backup/download',
    HISTORY_DOWNLOAD: (id: number | string) => `/admin/db-backup/history/${id}/download`,
    RESTORE: '/admin/db-backup/restore',
    HISTORY_DELETE: (id: number | string) => `/admin/db-backup/history/${id}`
  },
  APP_SETTINGS: {
    PUBLIC: '/public/app-settings',
    PUBLIC_LOGO: '/public/app-settings/logo',
    BASE: '/settings',
    LOGO: '/settings/logo'
  },
  AI: {
    STATUS: '/ai/status',
    CHAT: '/ai/chat',
    SESSIONS: '/ai/sessions',
    SESSION_MESSAGES: (id: number | string) => `/ai/sessions/${id}/messages`,
    SESSION_DETAIL: (id: number | string) => `/ai/sessions/${id}`,
    SETTINGS: '/ai/settings',
    TEST: '/ai/settings/test',
    MODELS: '/ai/settings/models'
  },
  DEPARTMENT_MASTERS: '/department-masters',
  REF_PERSON_MASTERS: '/ref-person-masters',
  RELATED_TO_MASTERS: '/related-to-masters'
};
