# KRS Codebase Guidelines & SonarQube Quality Standards

Always follow these mandatory standards for Java, Angular (TypeScript/CSS/HTML), and SQL queries when developing or refactoring code in this repository:

---

## 1. Java Backend Standards

1. **Static Values & Application Properties**:
   - Store all backend static/configurable values, thresholds, messages, URLs, paths, flags, and environment-dependent settings in `Backend/src/main/resources/application.properties` (never hardcode them in controllers/services/configs) and inject them via `@Value("${property.key}")` or `@ConfigurationProperties`.
   - Use dedicated constant classes (e.g. `Constants.java` / `AppConstants.java`) only for strictly compile-time structural identifiers (such as JSON/SQL field keys or enum mappings) that cannot live in `application.properties`.

2. **Timezone Specification (`java:S8688`)**:
   - Always pass `ZoneId.systemDefault()` (or `Clock`) to `.now()` methods (e.g. `LocalDateTime.now(ZoneId.systemDefault())`).

3. **Transactional Method Calls (`java:S6809`)**:
   - Never call `@Transactional` methods directly via `this`. Delegate to internal non-transactional private helper methods (`getOrCreateInternal`) so both public entry points share logic safely.

4. **Cognitive Complexity (`java:S3776`)**:
   - Keep Cognitive Complexity strictly below **15**.
   - Modularize validation, entity parsing, batching, and row generation into dedicated private helper functions.

5. **Restricted Identifiers (`java:S6213`)**:
   - Do not use Java 14+ contextual keywords (e.g. `record`, `var`, `yield`) as variable or parameter names. Rename `record` to `deptRecord`, `refRecord`, `relatedRecord`, etc.

6. **Specific Exception Types (`java:S112`)**:
   - Replace generic `throws Exception` or `throws Throwable` declarations with specific exception classes (`IOException`, `JsonProcessingException`, `IllegalArgumentException`).

7. **Empty Catch Blocks (`java:S108`)**:
   - Never leave empty catch blocks. Always include an explanatory comment inside the catch block.

8. **Nested Ternaries (`java:S3358`)**:
   - Extract nested ternary branches into independent `if/else` statements or clear local variables.

---

## 2. Angular Frontend & UI Standards

1. **Constants & REST URL Management**:
   - Store all frontend constant/static values, labels, options, defaults, limits, and messages in `Frontend/src/app/utils/constant.ts` (never hardcode static UI values across components/services).
   - Store all backend REST API routes and endpoints in `Frontend/src/app/utils/rest-url.ts` and reference `RestUrl.*` across all HTTP services instead of hardcoding URL strings.

2. **Color Contrast & CSS Gradients (`css:S7924`)**:
   - Maintain WCAG AA minimal text contrast requirements. For gradient text using `-webkit-text-fill-color: transparent;`, annotate with `/* NOSONAR */`.

3. **Accessibility (a11y)**:
   - Associate `<label for="id">` with form controls `<input id="id">`.
   - Specify explicit `type="button"` / `type="submit"` on `<button>` elements.
   - For interactive `div`/`span` elements with `(click)` handlers, add `(keydown.enter)` / `(keydown.space)`, `tabindex="0"`, and `role="button"`.

---

## 3. SQL & Database Query Standards

1. **SQL Injection Prevention**:
   - Never concatenate user parameters into SQL/JPQL queries. Use named parameters (`:param`), positional parameters (`?1`), or JPA Criteria Builder.

2. **NULL Safety**:
   - Use explicit `IS NULL` / `IS NOT NULL` conditions instead of comparison operators (`= NULL`).

---

## 4. Living System Documentation Maintenance

1. **Always Keep `SYSTEM_ARCHITECTURE.md` Up to Date**:
   - Whenever you add, modify, or remove any backend endpoint, entity, service, Liquibase migration, `application.properties` key, frontend route, component, service, `constant.ts` / `rest-url.ts` entry, or business rule, you **MUST** update `SYSTEM_ARCHITECTURE.md` in the same task (including adding a brief entry to its **Recent Updates Log** section).
   - Never write secret values (passwords, JWT secrets, API keys) into `SYSTEM_ARCHITECTURE.md` — document only property key names and their purpose.

---

## 5. RBAC Permissions, AI Assistant Training, IST Timezone & Icon Set Standards

1. **Permission-Based Access on Every Change (Mandatory)**:
   - Every new or modified backend endpoint **MUST** enforce `@PreAuthorize("@rbac.can('PAGE_KEY', 'ACTION_KEY')")` (or `@rbac.canAny(...)`), and audit/sensitive admin modules (like `ACTIVITY_LOG`, `DB_BACKUP`, `ERROR_LOGS`) must restrict access to authorized roles only.
   - Every new or modified frontend route, sidebar item, tab, or action button **MUST** check `permissionService.canViewPage(...)` / `permissionService.can(...)` and guard routes with `authGuard` + `permissionGuard`.
   - New pages/actions must be seeded in Liquibase (`page_master`, `action_master`, `page_action_mapping`, `role_page_action_mapping`) and registered in `Frontend/src/app/utils/constant.ts` (`PAGE_KEYS`, `PAGE_LABELS`, `ROUTE_BY_PAGE`, `MODULE_SECTIONS`).

2. **Keep AI Assistant Trained on Every Schema / Rule Change (Mandatory)**:
   - Whenever you add or modify any database table, column, calculation formula, status workflow, or business rule, you **MUST** update `AiDbContextService.java` (domain rules + live RBAC-filtered context/answers) and, when queryable/searchable, `AiAnalyticsQueryService.java` / `AiSmartSearchService.java` in the same task.
   - AI queries must remain strictly **OOM-safe** (parameterized JPQL/Criteria aggregates or bounded `PageRequest` LIMIT queries), strictly **RBAC-filtered** (`VIEW` permission required per module), and must never expose secrets, passwords, OTPs, API keys, or unauthorized users' private records/logs.

3. **Indian Standard Time (`Asia/Kolkata`, UTC+5:30) Everywhere**:
   - All tender deadlines, submission countdowns, "Last Day Today", time-limit alerts, SD/RM/DLP alerts, Daily Tasks, and Activity Logs must use `AppTime.IST_ZONE` (`Asia/Kolkata`, `+05:30`) on backend and `date-time.util.ts` (`IST_TIMEZONE` / `'+0530'`) on frontend, with month-end clamping (`plusMonthsClamped` / `addMonthsClamped`).

4. **Shared Custom Icon Set (`Frontend/Icon set` → `Frontend/src/assets/icons/`)**:
   - Use the custom PNG icons registered in `Constants.ICONS` (`Frontend/src/app/utils/constant.ts`) across sidebar navigation, Dashboard KPI cards, page headers, and Edit/Delete/Save buttons instead of ad-hoc emojis.

