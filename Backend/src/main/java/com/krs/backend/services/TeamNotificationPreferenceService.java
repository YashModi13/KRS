package com.krs.backend.services;

import com.krs.backend.models.NotificationModuleRule;
import com.krs.backend.models.TeamNotificationPreference;
import com.krs.backend.repositories.NotificationModuleRuleRepository;
import com.krs.backend.repositories.TeamNotificationPreferenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Manages per-manager, per-subordinate notification mute/filter preferences
 * backed dynamically by krs_schema.team_notification_preferences and
 * krs_schema.notification_module_rules.
 * Default (zero rows) = ALL notifications enabled.
 */
@Service
public class TeamNotificationPreferenceService {

    public static final String ACTION_ALL = "ALL";
    private static final Set<String> VALID_ACTIONS = Set.of("CREATE", "UPDATE", "DELETE", ACTION_ALL);

    private final TeamNotificationPreferenceRepository preferenceRepository;
    private final NotificationModuleRuleRepository moduleRuleRepository;

    public TeamNotificationPreferenceService(
            TeamNotificationPreferenceRepository preferenceRepository,
            NotificationModuleRuleRepository moduleRuleRepository
    ) {
        this.preferenceRepository = preferenceRepository;
        this.moduleRuleRepository = moduleRuleRepository;
    }

    /**
     * Checks whether a given manager should receive an action notification for a subordinate.
     */
    @Transactional(readOnly = true)
    public boolean shouldNotify(Long managerUserId, Long actorUserId, String actionType, String pageKey) {
        if (managerUserId == null || actorUserId == null) {
            return true;
        }
        List<TeamNotificationPreference> prefs = preferenceRepository
                .findByManagerUserIdAndMemberUserId(managerUserId, actorUserId);
        if (prefs.isEmpty()) {
            return true; // Default: all notifications enabled
        }

        String normalizedAction = normalizeAction(actionType);
        String normalizedPage = pageKey != null ? pageKey.trim().toUpperCase(Locale.ENGLISH) : "";

        for (TeamNotificationPreference pref : prefs) {
            if (Boolean.TRUE.equals(pref.getMuteAll())) {
                return false;
            }
            if (Boolean.FALSE.equals(pref.getIsEnabled())
                    && matchesPage(pref.getPageKey(), normalizedPage)
                    && matchesAction(pref.getActionType(), normalizedAction)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes status badge per subordinate for a manager: "ALL", "FILTERED", or "MUTED".
     */
    @Transactional(readOnly = true)
    public Map<Long, String> getStatusByMemberForManager(Long managerUserId) {
        Map<Long, String> result = new LinkedHashMap<>();
        if (managerUserId == null) {
            return result;
        }
        List<TeamNotificationPreference> all = preferenceRepository.findByManagerUserId(managerUserId);
        for (TeamNotificationPreference pref : all) {
            Long memberId = pref.getMemberUserId();
            if (Boolean.TRUE.equals(pref.getMuteAll())) {
                result.put(memberId, "MUTED");
            } else if (Boolean.FALSE.equals(pref.getIsEnabled())) {
                result.putIfAbsent(memberId, "FILTERED");
            }
        }
        return result;
    }

    /**
     * Builds the dynamic page x action preference matrix for a manager viewing one team member.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getMemberPreferenceMatrix(Long managerUserId, Long memberUserId) {
        List<TeamNotificationPreference> prefs = preferenceRepository
                .findByManagerUserIdAndMemberUserId(managerUserId, memberUserId);
        boolean muteAll = prefs.stream().anyMatch(p -> Boolean.TRUE.equals(p.getMuteAll()));

        List<Map<String, Object>> pageEntries = buildDynamicPageCatalog();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> page : pageEntries) {
            String pageKey = String.valueOf(page.get("pageKey"));
            Map<String, Object> row = new LinkedHashMap<>(page);
            row.put("allowCreate", !muteAll && isActionAllowedInList(prefs, pageKey, "CREATE"));
            row.put("allowUpdate", !muteAll && isActionAllowedInList(prefs, pageKey, "UPDATE"));
            row.put("allowDelete", !muteAll && isActionAllowedInList(prefs, pageKey, "DELETE"));
            rows.add(row);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("memberUserId", memberUserId);
        response.put("muteAll", muteAll);
        response.put("status", resolveOverallStatus(muteAll, prefs));
        response.put("pages", rows);
        return response;
    }

    /**
     * Replaces preferences for (manager, member). Storing only muted overrides keeps DB compact
     * and preserves default = ALL enabled for any newly added future module automatically.
     */
    @Transactional
    public Map<String, Object> saveMemberPreferences(
            Long managerUserId,
            Long memberUserId,
            boolean muteAll,
            List<Map<String, Object>> disabledRules
    ) {
        preferenceRepository.deleteByManagerUserIdAndMemberUserId(managerUserId, memberUserId);
        preferenceRepository.flush();

        if (muteAll) {
            preferenceRepository.save(TeamNotificationPreference.builder()
                    .managerUserId(managerUserId)
                    .memberUserId(memberUserId)
                    .muteAll(true)
                    .isEnabled(false)
                    .build());
        } else if (disabledRules != null && !disabledRules.isEmpty()) {
            List<TeamNotificationPreference> toSave = new ArrayList<>();
            for (Map<String, Object> item : disabledRules) {
                Object pageObj = item.get("pageKey");
                Object actionObj = item.get("actionType");
                String pageKey = pageObj != null ? String.valueOf(pageObj).trim().toUpperCase(Locale.ENGLISH) : "";
                String actionType = actionObj != null ? String.valueOf(actionObj).trim().toUpperCase(Locale.ENGLISH) : "";
                if (pageKey.isEmpty() || !VALID_ACTIONS.contains(actionType)) {
                    continue;
                }
                toSave.add(TeamNotificationPreference.builder()
                        .managerUserId(managerUserId)
                        .memberUserId(memberUserId)
                        .muteAll(false)
                        .pageKey(pageKey)
                        .actionType(actionType)
                        .isEnabled(false)
                        .build());
            }
            if (!toSave.isEmpty()) {
                preferenceRepository.saveAll(toSave);
            }
        }
        return getMemberPreferenceMatrix(managerUserId, memberUserId);
    }

    private List<Map<String, Object>> buildDynamicPageCatalog() {
        List<NotificationModuleRule> rules = new ArrayList<>(
                moduleRuleRepository.findByIsEnabledTrueOrderBySortOrderAscIdAsc()
        );
        // Prefer root module rules (pathContains is blank) so page labels are e.g. "Project" / "Tender"
        // instead of sub-action rules like "Site Location" or "Backup Schedule".
        rules.sort((a, b) -> {
            int ca = (a.getPathContains() == null || a.getPathContains().isBlank()) ? 0 : 1;
            int cb = (b.getPathContains() == null || b.getPathContains().isBlank()) ? 0 : 1;
            if (ca != cb) {
                return Integer.compare(ca, cb);
            }
            int la = a.getApiPrefix() != null ? a.getApiPrefix().length() : 0;
            int lb = b.getApiPrefix() != null ? b.getApiPrefix().length() : 0;
            if (la != lb) {
                return Integer.compare(la, lb);
            }
            return Integer.compare(
                    a.getSortOrder() != null ? a.getSortOrder() : 100,
                    b.getSortOrder() != null ? b.getSortOrder() : 100
            );
        });
        Map<String, Map<String, Object>> uniquePages = new LinkedHashMap<>();
        for (NotificationModuleRule rule : rules) {
            String rawKey = rule.getPageKey();
            if (rawKey == null || rawKey.isBlank()) {
                continue;
            }
            String pageKey = rawKey.trim().toUpperCase(Locale.ENGLISH);
            if (!uniquePages.containsKey(pageKey)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("pageKey", pageKey);
                item.put("label", rule.getLabel());
                item.put("icon", rule.getIcon() != null ? rule.getIcon() : "🔔");
                uniquePages.put(pageKey, item);
            }
        }
        return new ArrayList<>(uniquePages.values());
    }

    private boolean isActionAllowedInList(List<TeamNotificationPreference> prefs, String pageKey, String action) {
        for (TeamNotificationPreference pref : prefs) {
            if (Boolean.FALSE.equals(pref.getIsEnabled())
                    && matchesPage(pref.getPageKey(), pageKey)
                    && matchesAction(pref.getActionType(), action)) {
                return false;
            }
        }
        return true;
    }

    private String resolveOverallStatus(boolean muteAll, List<TeamNotificationPreference> prefs) {
        if (muteAll) {
            return "MUTED";
        }
        boolean hasDisabled = prefs.stream().anyMatch(p -> Boolean.FALSE.equals(p.getIsEnabled()));
        return hasDisabled ? "FILTERED" : "ALL";
    }

    private boolean matchesPage(String prefPage, String actualPage) {
        if (prefPage == null || prefPage.isBlank() || ACTION_ALL.equalsIgnoreCase(prefPage)) {
            return true;
        }
        return prefPage.trim().equalsIgnoreCase(actualPage);
    }

    private boolean matchesAction(String prefAction, String actualAction) {
        if (prefAction == null || prefAction.isBlank() || ACTION_ALL.equalsIgnoreCase(prefAction)) {
            return true;
        }
        return prefAction.trim().equalsIgnoreCase(actualAction);
    }

    private String normalizeAction(String raw) {
        if (raw == null || raw.isBlank()) {
            return ACTION_ALL;
        }
        String upper = raw.trim().toUpperCase(Locale.ENGLISH);
        return switch (upper) {
            case "POST", "CREATE", "ADD" -> "CREATE";
            case "PUT", "PATCH", "UPDATE", "EDIT" -> "UPDATE";
            case "DELETE", "REMOVE" -> "DELETE";
            default -> ACTION_ALL;
        };
    }
}
