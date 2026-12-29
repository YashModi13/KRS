import { PermissionService } from '../services/permission.service';

export interface NotificationModuleRuleMeta {
  apiPrefix: string;
  pathContains?: string | null;
  label: string;
  targetRoute: string;
  targetRouteTemplate?: string | null;
  deepLinkParam?: string | null;
  pageKey?: string | null;
  icon?: string | null;
  actionLabel?: string | null;
  notifType?: string | null;
}

export interface NotificationTarget {
  url: string;
  label: string;
  requiredPage?: string | null;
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

const API_PATH_IN_MSG_REGEX = /\[(\/api\/[^\]]+)\]/i;
const NUMERIC_ID_REGEX = /\/(\d+)(?=\/|$)/;

/** Runtime cache populated dynamically from GET /api/notifications/module-rules/meta. */
let dynamicRules: NotificationModuleRuleMeta[] = [];

export function setDynamicNotificationRules(rules: NotificationModuleRuleMeta[]): void {
  dynamicRules = Array.isArray(rules) ? [...rules] : [];
}

export function getDynamicNotificationRules(): NotificationModuleRuleMeta[] {
  return dynamicRules;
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
  const matchedRule = matchRuleForNotification(notif);
  const candidateUrl = inferBestRouteUrl(notif, matchedRule);
  if (!candidateUrl) {
    return null;
  }

  const basePath = candidateUrl.split('?')[0];
  const ruleForPage = matchedRule || findRuleByRoute(basePath);
  const requiredPage = ruleForPage?.pageKey || null;

  if (requiredPage && !permissionService.canViewPage(requiredPage)) {
    return null;
  }

  const label = resolveActionLabel(candidateUrl, ruleForPage);
  return { url: candidateUrl, label, requiredPage };
}

export function resolveDynamicNotificationIcon(notif: NotificationRouteSource): string | null {
  const rule = matchRuleForNotification(notif);
  return rule?.icon?.trim() || null;
}

function matchRuleForNotification(notif: NotificationRouteSource): NotificationModuleRuleMeta | null {
  if (dynamicRules.length === 0) {
    return null;
  }
  // 1. Legacy API path embedded in message
  const apiMatch = notif.message ? API_PATH_IN_MSG_REGEX.exec(notif.message) : null;
  if (apiMatch && apiMatch[1]) {
    const byApi = findRuleByApiPath(apiMatch[1]);
    if (byApi) return byApi;
  }
  // 2. Match by explicit targetRoute (including tab query param if present)
  if (notif.targetRoute) {
    const byRoute = findRuleByRoute(notif.targetRoute);
    if (byRoute) return byRoute;
  }
  // 3. Match by entityType label
  const entityType = (notif.entityType || '').toUpperCase().replace(/_/g, ' ').trim();
  if (entityType) {
    const byEntity = dynamicRules.find(r => r.label.toUpperCase() === entityType);
    if (byEntity) return byEntity;
  }
  // 4. Match by notification type
  const notifType = (notif.type || '').toUpperCase().trim();
  if (notifType && notifType !== 'GENERAL') {
    const byType = dynamicRules.find(r => (r.notifType || '').toUpperCase() === notifType);
    if (byType) return byType;
  }
  return null;
}

function findRuleByApiPath(apiPath: string): NotificationModuleRuleMeta | null {
  const lower = apiPath.toLowerCase();
  for (const rule of dynamicRules) {
    if (!rule.apiPrefix || !apiPath.startsWith(rule.apiPrefix)) continue;
    const contains = rule.pathContains?.trim().toLowerCase();
    if (!contains || lower.includes(contains)) {
      return rule;
    }
  }
  return null;
}

function findRuleByRoute(routeUrl: string): NotificationModuleRuleMeta | null {
  const cleanUrl = routeUrl.trim();
  const basePath = cleanUrl.split('?')[0];
  // Prefer exact template match with matching tab query param when available
  if (cleanUrl.includes('tab=')) {
    const tabMatch = /tab=([^&]+)/i.exec(cleanUrl);
    if (tabMatch) {
      const tabVal = `tab=${tabMatch[1].toLowerCase()}`;
      const exactTab = dynamicRules.find(r =>
        r.targetRoute.split('?')[0] === basePath
        && (r.targetRouteTemplate || r.targetRoute).toLowerCase().includes(tabVal)
      );
      if (exactTab) return exactTab;
    }
  }
  // Prefer root module rule (without pathContains) so /projects?openId=33 resolves to "Project" instead of "Site Location"
  const rootMatch = dynamicRules.find(r =>
    (!r.pathContains || !r.pathContains.trim()) && r.targetRoute.split('?')[0] === basePath
  );
  if (rootMatch) {
    return rootMatch;
  }
  return dynamicRules.find(r => r.targetRoute.split('?')[0] === basePath) || null;
}

function inferBestRouteUrl(
  notif: NotificationRouteSource,
  matchedRule: NotificationModuleRuleMeta | null
): string | null {
  const lowerMsg = (notif.message || '').toLowerCase();
  const isDeleted = lowerMsg.includes('deleted');
  const id = sanitizeNumericId(notif.entityId);

  const apiMatch = notif.message ? API_PATH_IN_MSG_REGEX.exec(notif.message) : null;
  if (apiMatch && apiMatch[1] && matchedRule) {
    const apiId = extractFirstId(apiMatch[1]) || id;
    return applyRouteTemplate(matchedRule, apiId, isDeleted);
  }

  const explicit = notif.targetRoute?.trim();
  if (explicit) {
    if (!explicit.includes('?') && matchedRule && id && !isDeleted) {
      return applyRouteTemplate(matchedRule, id, false);
    }
    return explicit;
  }

  if (matchedRule) {
    return applyRouteTemplate(matchedRule, id, isDeleted);
  }
  return null;
}

function applyRouteTemplate(
  rule: NotificationModuleRuleMeta,
  id: string | null,
  isDeleted: boolean
): string {
  if (!id || isDeleted) {
    return rule.targetRoute;
  }
  if (rule.targetRouteTemplate && rule.targetRouteTemplate.trim()) {
    return rule.targetRouteTemplate.replace('{id}', id);
  }
  if (rule.deepLinkParam && rule.deepLinkParam.trim()) {
    const sep = rule.targetRoute.includes('?') ? '&' : '?';
    return `${rule.targetRoute}${sep}${rule.deepLinkParam.trim()}=${id}`;
  }
  return rule.targetRoute;
}

function resolveActionLabel(url: string, rule: NotificationModuleRuleMeta | null): string {
  if (rule?.actionLabel && rule.actionLabel.trim()) {
    return rule.actionLabel.trim();
  }
  if (rule?.label && rule.label.trim()) {
    return `Open ${rule.label.trim()} →`;
  }
  const hasId = url.includes('?');
  return hasId ? 'Open Details →' : 'Open →';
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
