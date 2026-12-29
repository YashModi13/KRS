import { Constants } from './constant';
import { PermissionService } from '../services/permission.service';

export interface NotificationTarget {
  url: string;
  label: string;
  requiredPage: string;
}

export interface AuditFieldChange {
  field: string;
  label: string;
  oldValue?: string | null;
  newValue?: string | null;
}

export interface AuditMetadata {
  action: 'CREATE' | 'UPDATE' | 'DELETE' | string;
  module?: string;
  recordLabel?: string;
  fields: AuditFieldChange[];
}

export interface NotificationRouteSource {
  title?: string | null;
  message?: string | null;
  type?: string | null;
  targetRoute?: string | null;
  entityType?: string | null;
  entityId?: string | null;
  metadataJson?: string | null;
}

export function parseAuditMetadata(metadataJson: string | null | undefined): AuditMetadata | null {
  if (!metadataJson || !metadataJson.trim()) {
    return null;
  }
  try {
    const parsed = JSON.parse(metadataJson) as Partial<AuditMetadata>;
    if (!parsed || typeof parsed !== 'object') {
      return null;
    }
    const fields = Array.isArray(parsed.fields)
      ? parsed.fields.filter(f => f && (f.label || f.field))
      : [];
    return {
      action: String(parsed.action || 'UPDATE').toUpperCase(),
      module: parsed.module ? String(parsed.module) : undefined,
      recordLabel: parsed.recordLabel ? String(parsed.recordLabel) : undefined,
      fields
    };
  } catch {
    // Malformed metadata JSON ignored safely so notification still renders.
    return null;
  }
}

const ROUTE_PAGE_RULES: Array<{ prefix: string; page: string }> = [
  { prefix: '/admin/db-backup', page: Constants.PAGE_KEYS.DB_BACKUP },
  { prefix: '/admin/email-settings', page: Constants.PAGE_KEYS.EMAIL_SETTINGS },
  { prefix: '/admin/error-logs', page: Constants.PAGE_KEYS.ERROR_LOGS },
  { prefix: '/admin/master-data', page: Constants.PAGE_KEYS.MASTER_DATA },
  { prefix: '/admin/users', page: Constants.PAGE_KEYS.USER_MANAGEMENT },
  { prefix: '/admin/roles', page: Constants.PAGE_KEYS.ROLE_MANAGEMENT },
  { prefix: '/new-tenders', page: Constants.PAGE_KEYS.NEW_TENDERS },
  { prefix: '/projects', page: Constants.PAGE_KEYS.PROJECTS },
  { prefix: '/ra-bills', page: Constants.PAGE_KEYS.RA_BILLS },
  { prefix: '/deposits', page: Constants.PAGE_KEYS.DEPOSITS },
  { prefix: '/approvals', page: Constants.PAGE_KEYS.APPROVALS },
  { prefix: '/eot', page: Constants.PAGE_KEYS.TIME_EXTENSIONS },
  { prefix: '/completion', page: Constants.PAGE_KEYS.COMPLETION },
  { prefix: '/daily-tasks', page: Constants.PAGE_KEYS.DAILY_TASKS },
  { prefix: '/settings', page: Constants.PAGE_KEYS.SETTINGS },
  { prefix: '/dashboard', page: Constants.PAGE_KEYS.DASHBOARD }
];

const API_PATH_IN_MSG_REGEX = /\[(\/api\/[^\]]+)\]/i;
const NUMERIC_ID_REGEX = /\/(\d+)(?=\/|$)/;

/** Removes legacy trailing raw API path brackets like " [/api/projects/33/locations]" for cleaner UI display. */
export function formatNotificationMessage(message: string | null | undefined): string {
  if (!message) {
    return '';
  }
  return message.replace(/\s*\[\/api\/[^\]]+\](?=\.?$)/i, '').trim();
}

export function resolveNotificationTarget(
  notif: NotificationRouteSource,
  permissionService: PermissionService
): NotificationTarget | null {
  const candidateUrl = inferBestRouteUrl(notif);
  if (!candidateUrl) {
    return null;
  }

  const basePath = candidateUrl.split('?')[0];
  const rule = ROUTE_PAGE_RULES.find(r => basePath.startsWith(r.prefix));
  if (!rule) {
    return null;
  }

  if (!permissionService.canViewPage(rule.page)) {
    return null;
  }

  return {
    url: candidateUrl,
    label: buildActionLabel(candidateUrl),
    requiredPage: rule.page
  };
}

function inferBestRouteUrl(notif: NotificationRouteSource): string | null {
  // 1. If a legacy message contains a raw API path like [/api/projects/33/locations], derive exact deep link.
  const apiMatch = notif.message ? API_PATH_IN_MSG_REGEX.exec(notif.message) : null;
  if (apiMatch && apiMatch[1]) {
    const derived = routeFromApiPath(apiMatch[1]);
    if (derived) {
      return derived;
    }
  }

  // 2. Use explicit targetRoute, enriching bare routes with entityId when available.
  const explicit = notif.targetRoute?.trim();
  if (explicit) {
    return enrichRouteWithEntity(explicit, notif.entityId, notif.message);
  }

  // 3. Fallback by entityType / type when older rows have no targetRoute.
  const entityType = (notif.entityType || '').toUpperCase();
  const type = (notif.type || '').toUpperCase();
  const id = sanitizeNumericId(notif.entityId);

  if (entityType === 'USER' || entityType === 'USER_MANAGEMENT') {
    return id ? `/admin/users?editId=${id}` : '/admin/users';
  }
  if (entityType === 'ROLE' || entityType === 'ROLE_MANAGEMENT' || entityType === 'PERMISSIONS') {
    return id ? `/admin/roles?editId=${id}` : '/admin/roles';
  }
  if (entityType === 'PROJECTS' || entityType === 'PROJECT') {
    return id ? `/projects?openId=${id}` : '/projects';
  }
  if (entityType === 'NEW_TENDER' || entityType === 'NEW_TENDERS' || entityType === 'TENDER') {
    return id ? `/new-tenders?editId=${id}` : '/new-tenders';
  }
  if (entityType === 'TASK' || entityType === 'DAILY_TASKS' || entityType === 'DASHBOARD_TASKS') {
    return '/daily-tasks';
  }
  if (entityType === 'RA_BILLS' || entityType === 'RA_BILL') {
    return id ? `/ra-bills?billId=${id}` : '/ra-bills';
  }
  if (entityType === 'APPROVALS' || entityType === 'APPROVAL') {
    return '/approvals';
  }
  if (entityType === 'DEPOSITS' || type.includes('RM') || type.includes('SD')) {
    return '/deposits';
  }
  if (type.includes('DB_BACKUP') || entityType.includes('BACKUP') || entityType.includes('RESTORE')) {
    return '/admin/db-backup';
  }
  if (type.includes('TIME_LIMIT') || type.includes('OVERDUE')) {
    return '/dashboard';
  }
  return null;
}

function routeFromApiPath(apiPath: string): string | null {
  const lower = apiPath.toLowerCase();
  if (lower.startsWith('/api/projects/') || lower.startsWith('/api/tenders/')) {
    const id = extractFirstId(apiPath);
    if (!id) return '/projects';
    if (lower.includes('/locations')) return `/projects?openId=${id}&tab=locations`;
    if (lower.includes('/documents')) return `/projects?openId=${id}&tab=documents`;
    if (lower.includes('/approvals')) return `/projects?openId=${id}&tab=approvals`;
    if (lower.includes('/ra-bills')) return `/projects?openId=${id}&tab=rabills`;
    return `/projects?openId=${id}`;
  }
  if (lower.startsWith('/api/new-tenders')) {
    const id = extractFirstId(apiPath);
    return id ? `/new-tenders?editId=${id}` : '/new-tenders';
  }
  if (lower.startsWith('/api/ra-bills')) {
    const id = extractFirstId(apiPath);
    return id ? `/ra-bills?billId=${id}` : '/ra-bills';
  }
  if (lower.startsWith('/api/users')) {
    const id = extractFirstId(apiPath);
    return id ? `/admin/users?editId=${id}` : '/admin/users';
  }
  if (lower.startsWith('/api/roles')) {
    const id = extractFirstId(apiPath);
    return id ? `/admin/roles?editId=${id}` : '/admin/roles';
  }
  if (lower.startsWith('/api/permissions')) return '/admin/roles';
  if (lower.startsWith('/api/deposits')) return '/deposits';
  if (lower.startsWith('/api/approvals')) return '/approvals';
  if (lower.startsWith('/api/tasks')) return '/daily-tasks';
  if (lower.startsWith('/api/department-masters')) return '/admin/master-data?tab=department';
  if (lower.startsWith('/api/ref-person-masters')) return '/admin/master-data?tab=ref_person';
  if (lower.startsWith('/api/related-to-masters')) return '/admin/master-data?tab=related_to';
  if (lower.startsWith('/api/admin/db-backup')) return '/admin/db-backup';
  if (lower.startsWith('/api/admin/email')) return '/admin/email-settings';
  if (lower.startsWith('/api/admin/error-logs')) return '/admin/error-logs';
  if (lower.startsWith('/api/settings')) return '/settings';
  return null;
}

function enrichRouteWithEntity(route: string, entityId?: string | null, message?: string | null): string {
  if (route.includes('?')) {
    return route;
  }
  const id = sanitizeNumericId(entityId);
  const lowerMsg = (message || '').toLowerCase();
  const isDeleted = lowerMsg.includes('deleted');

  if (!id || isDeleted) {
    return route;
  }
  switch (route) {
    case '/projects':
      return `/projects?openId=${id}`;
    case '/new-tenders':
      return `/new-tenders?editId=${id}`;
    case '/ra-bills':
      return `/ra-bills?billId=${id}`;
    case '/admin/users':
      return `/admin/users?editId=${id}`;
    case '/admin/roles':
      return `/admin/roles?editId=${id}`;
    default:
      return route;
  }
}

function buildActionLabel(url: string): string {
  const [path, query = ''] = url.split('?');
  if (path === '/projects') {
    if (query.includes('tab=locations')) return 'Open Locations →';
    if (query.includes('tab=documents')) return 'Open Documents →';
    if (query.includes('tab=approvals')) return 'Open Approvals →';
    if (query.includes('tab=rabills')) return 'Open RA Bills →';
    if (query.includes('openId=')) return 'Open Project →';
    return 'View Projects →';
  }
  if (path === '/new-tenders') return query.includes('editId=') ? 'Open Tender →' : 'View Tenders →';
  if (path === '/ra-bills') return query.includes('billId=') ? 'Open RA Bill →' : 'View RA Bills →';
  if (path === '/deposits') return 'View Deposits →';
  if (path === '/approvals') return 'View Approvals →';
  if (path === '/daily-tasks') return 'Open Tasks →';
  if (path === '/admin/users') return query.includes('editId=') ? 'Open User →' : 'View Users →';
  if (path === '/admin/roles') return query.includes('editId=') ? 'Open Role →' : 'View Roles →';
  if (path === '/admin/master-data') return 'View Master Data →';
  if (path === '/admin/db-backup') return 'Open Backups →';
  if (path === '/admin/email-settings') return 'Open Email Logs →';
  if (path === '/admin/error-logs') return 'View Error Logs →';
  if (path === '/settings') return 'Open Settings →';
  if (path === '/dashboard') return 'Open Dashboard →';
  return 'Open →';
}

function extractFirstId(apiPath: string): string | null {
  const match = NUMERIC_ID_REGEX.exec(apiPath);
  return match ? match[1] : null;
}

function sanitizeNumericId(id: string | null | undefined): string | null {
  if (!id) {
    return null;
  }
  const trimmed = String(id).trim();
  return /^\d+$/.test(trimmed) ? trimmed : null;
}
