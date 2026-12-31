# KRS Construction Management System — Architecture & Codebase Documentation

> **Maintenance Rule:** Update this file whenever any backend endpoint, entity, service, Liquibase migration, configuration property, frontend route, component, service, constant, or business rule is added, changed, or removed. (Enforced via [GEMINI.md](./GEMINI.md).)

---

## 1. System Overview

KRS Construction Management is a full-stack web application for managing government/PWD construction tenders, sub-site locations, time limits, RA (Running Account) bills, documents, approvals, daily tasks, master data, role-based access control (RBAC), and system error logs.

| Layer | Technology | Hosting / Runtime |
| --- | --- | --- |
| **Frontend** | Angular 17 (standalone components), TypeScript 5.4, RxJS 7.8 | Vercel (`krs-construction.vercel.app`) |
| **Backend** | Spring Boot `4.2.0-M1` (Java 21, Maven, Jackson `3.1.5`, Lombok) | Render Docker (`krs-backend-uv4l.onrender.com`, port `8080` prod / `8081` local) |
| **Database** | PostgreSQL (`krs_schema`) managed by Liquibase | Local PostgreSQL or Neon Cloud PostgreSQL (switched via `islocaldbconnect`) |
| **Object Storage** | AWS SDK v2 S3 client + local filesystem fallback | Neon Object Storage (S3-compatible) |
| **Security** | Spring Security + Stateless JWT (`jjwt` 0.11.5) + BCrypt + RBAC | Bearer token via `AuthInterceptor` |
| **Excel Processing** | Apache POI `5.2.5` (`poi`, `poi-ooxml`) | Streaming bulk upload/export & templates |

---

## 2. Repository Structure

```text
c:\Projects\KRS\
├── Backend/
│   ├── Dockerfile
│   ├── pom.xml
│   ├── render.yaml
│   └── src/main/
│       ├── java/com/krs/backend/
│       │   ├── BackendApplication.java
│       │   ├── LiquibaseConfig.java
│       │   ├── config/          (DataSourceConfig)
│       │   ├── controllers/     (16 REST controllers)
│       │   ├── dto/             (PermissionDTO)
│       │   ├── enums/           (ProjectExcelColumn)
│       │   ├── exceptions/      (GlobalExceptionHandler)
│       │   ├── models/          (29 JPA entities & converters/enums)
│       │   ├── repositories/    (25 Spring Data JPA repositories)
│       │   ├── scheduler/       (KeepAliveScheduler)
│       │   ├── security/        (AuthTokenFilter, JwtUtils, UserDetailsServiceImpl, WebSecurityConfig)
│       │   └── services/        (9 service classes)
│       └── resources/
│           ├── application.properties
│           └── db/changelog/
│               ├── db.changelog-master.xml
│               └── changes/     (v1 through v32 SQL migrations)
├── Frontend/
│   ├── package.json
│   └── src/
│       ├── index.html
│       ├── main.ts
│       ├── styles.css
│       └── app/
│           ├── app.component.{ts,html,css}
│           ├── app.config.ts
│           ├── app.routes.ts
│           ├── auth.guard.ts
│           ├── components/      (feature views + shared RA Bill modal)
│           ├── services/        (HTTP, auth, theme, toast, permissions, etc.)
│           └── utils/
│               ├── constant.ts  (frontend constants & environment toggle)
│               └── rest-url.ts  (centralized REST endpoint paths)
├── SQL/                         (seed/reference SQL scripts)
├── GEMINI.md                    (mandatory agent & SonarQube guidelines)
├── SYSTEM_ARCHITECTURE.md       (this file)
├── DEPLOYMENT_GUIDE.md
└── README.md
```

---

## 3. Backend Architecture

### 3.1 Configuration & Environment Properties

All backend runtime and configurable values are defined in `Backend/src/main/resources/application.properties` (overridable by environment variables). Key properties:

| Property Key | Env Override | Purpose |
| --- | --- | --- |
| `islocaldbconnect` | `IS_LOCAL_DB_CONNECT` | `true` → Local PostgreSQL, `false` → Neon Cloud PostgreSQL |
| `db.local.url` / `username` / `password` | `LOCAL_DB_*` | Local PostgreSQL connection settings |
| `db.neon.url` / `username` / `password` | `NEON_DB_*` | Neon PostgreSQL connection settings |
| `spring.datasource.driver-class-name` | — | `org.postgresql.Driver` |
| `spring.datasource.hikari.*` | — | HikariCP pool sizing, timeouts, keepalive, validation |
| `spring.jpa.hibernate.ddl-auto` | — | `none` (schema managed strictly by Liquibase) |
| `spring.jpa.open-in-view` | — | `false` (all lazy associations must be loaded inside `@Transactional`) |
| `spring.liquibase.*` | `DB_SCHEMA` | Changelog `db/changelog/db.changelog-master.xml`, schema `krs_schema` |
| `app.cors.origins` | `CORS_ORIGINS` | Allowed CORS origins (comma-separated patterns) |
| `jwt.secret` / `jwt.expiration` | `JWT_SECRET` / `JWT_EXPIRATION` | JWT signing key and TTL (default 24h) |
| `server.port` / `server.address` | `PORT` | `8081` local / `8080` Render Docker |
| `app.messages.error.unauthorized` | — | JSON message returned on HTTP `401` |
| `app.messages.validation.department-required` | — | Validation error when saving a project without Department Name |
| `app.messages.validation.tender-id-required` | — | Validation error when saving a project without Tender ID |
| `app.messages.validation.tender-id-duplicate` | — | Validation error when Tender ID already exists (`%s` format) |
| `app.messages.validation.location-block-required` | — | Validation error when saving a sub-site without Block / Taluka |
| `app.messages.validation.location-school-id-required` | — | Validation error when saving a sub-site without School ID |
| `app.messages.validation.location-school-name-required` | — | Validation error when saving a sub-site without School Name |
| `app.messages.validation.location-start-date-before-wo` | — | Validation error when sub-site Start Date is earlier than project Work Order Date (`%s` format) |
| `app.messages.validation.emd-release-date-required` / `withheld-release-date-required` / `deposit-release-date-required` / `sd-release-date-required` / `rm-first-release-date-required` / `rm-last-release-date-required` | — | Validation messages requiring release dates when EMD/Withheld is `Released`, SD Released is checked, or Deposit/RM part is `Received` |
| `app.db-backup.schema` / `s3-prefix` / `local-dir` | `DB_SCHEMA`, `AWS_S3_DB_BACKUPS_PREFIX`, `FILE_DB_BACKUP_DIR` | Database Backup & Restore schema, S3 prefix (`db-backups`), and local fallback directory |
| `app.db-backup.scheduler.*` | `DB_BACKUP_SCHEDULER_*` | Default Auto S3 Backup Scheduler settings (`enabled-default`, `frequency-default`, `time-default`, `day-of-week-default`, `interval-hours-default`, `timezone-default`, `poll-interval-ms`, `initial-delay-ms`) |
| `app.messages.db-backup.*` | — | Validation/status messages for SQL backup upload, restore, S3 upload errors, scheduler config, and history records |
| `app.tender-reminder.days-window` | — | Reminder lead window in days for `Not Submitted` tenders (`7`) |
| `app.messages.validation.tender-submitted-on-required` / `tender-result-requires-submission` / `tender-award-requires-submission` / `excel-file-required` | — | List 3 validation messages for New Tender submission workflow and Excel import |
| `app.messages.validation.tender-not-found` / `approval-not-found` / `tender-already-awarded` | — | Validation messages for `NewTenderController` and `ApprovalController` |
| `file.upload-dir` | `FILE_UPLOAD_DIR` | Local project document upload directory fallback (`uploads/documents`) |
| `file.ra-bill-upload-dir` | `FILE_RA_BILL_UPLOAD_DIR` | Local RA bill copy upload directory fallback (`uploads/ra-bills`) |
| `spring.servlet.multipart.max-file-size` / `max-request-size` | `MAX_UPLOAD_FILE_SIZE` / `MAX_UPLOAD_REQUEST_SIZE` | Multipart upload limits (`25MB` / `30MB`, replacing Spring Boot's `1MB` default) |
| `aws.s3.enabled` / `endpoint` / `access-key` / `secret-key` / `region` / `bucket` / `ra-bills-prefix` / `documents-prefix` | `AWS_S3_*`, `AWS_ENDPOINT_URL_S3`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_REGION` | External S3-compatible object storage (Neon / Cloudflare R2 / Backblaze B2 / AWS S3) for RA bills & project documents |
| `app.messages.validation.file-empty` / `file-too-large` | — | File upload validation messages (`GlobalExceptionHandler` returns HTTP `413` on oversize uploads) |
| `app.dashboard.max-time-limit-days` | — | Threshold exposed via `/api/projects/config` (default `120`) |
| `app.settings.*` / `app.messages.settings.*` | `APP_ORG_TITLE`, `APP_DEFAULT_FISCAL_YEAR`, `APP_LOGIN_TAGLINE`, `APP_LOGIN_FOOTER`, `AWS_S3_BRANDING_PREFIX`, `FILE_BRANDING_UPLOAD_DIR`, `APP_LOGO_MAX_SIZE_BYTES` | DB-backed General, Branding, Logo & Login Page settings defaults and validation messages |
| `app.websocket.*` | `WEBSOCKET_ENABLED`, `WEBSOCKET_PATH`, `WEBSOCKET_HEARTBEAT_MS`, `WEBSOCKET_MAX_IDLE_TIMEOUT_MS` | Native Jakarta WebSocket endpoint (`/ws/updates`) for real-time auto-refresh across all pages |
| `app.scheduler.*` | `SCHEDULER_VIRTUAL_THREADS_ENABLED`, `SCHEDULER_THREAD_NAME_PREFIX`, `SCHEDULER_POOL_SIZE`, `SCHEDULER_TERMINATION_TIMEOUT_MS` | Central `SchedulerConfig` (`SimpleAsyncTaskScheduler` with Java 21 virtual threads enabled by default) |
| `app.keepalive.enabled` / `url` / `fixed-rate-ms` / `initial-delay-ms` | `KEEPALIVE_*` | Periodic self-ping to keep Render free instance warm |
| `app.name` | `APP_NAME` | Application display name used in email templates |
| `brevo.api.key` / `url` | `BREVO_API_KEY` / `BREVO_API_URL` | Brevo transactional email API key (secret — override via env var) and endpoint URL |
| `brevo.sender.name` / `email` | `BREVO_SENDER_NAME` / `BREVO_SENDER_EMAIL` | Default verified Brevo sender name and email |
| `brevo.daily-limit` | `BREVO_DAILY_LIMIT` | Default free daily email limit (`300`/day) |
| `app.email.logo-url` | `EMAIL_LOGO_URL` | Application logo URL embedded in OTP and email templates |
| `app.auth.otp.expiry-minutes` / `max-attempts` / `resend-cooldown-seconds` | `OTP_*` | Default 2FA OTP validity, retry limit, and resend cooldown |
| `app.messages.email.*` | — | Configurable email service status/error messages |
| `app.notifications.hierarchy-enabled` / `notify-full-chain` | `NOTIFICATIONS_HIERARCHY_ENABLED`, `NOTIFICATIONS_NOTIFY_FULL_CHAIN` | Automatically notifies reporting managers (full chain with cycle guard) when inner/subordinate users add, update, delete, or restore data |
| `app.messages.rbac.role-not-found` / `user-not-found` / `super-admin-protected` / `super-admin-only-role-hierarchy` | — | RBAC permission matrix & SUPER_ADMIN-only role/hierarchy validation messages |

> **Security Note:** Do not commit real credentials into docs. In production, override DB, JWT, and S3 properties strictly through environment variables (`render.yaml` / platform secrets).

### 3.2 REST Controllers & Endpoints

#### Public Routes (no JWT required)
Configured in `WebSecurityConfig`: `/`, `/favicon.ico`, `/healthz`, `/api/auth/**`, `/api/test/**`, `/api/public/**`, and `/ws/updates` (JWT validated inside WebSocket handshake) (plus `DispatcherType.ASYNC` and `DispatcherType.ERROR`).

| Controller | Base Path | Methods & Paths |
| --- | --- | --- |
| `HealthController` | `/`, `/healthz` | `GET /`, `GET /healthz` (Render health-check probe, prevents spurious `401` logs) |
| `AuthController` | `/api/auth` | `POST /login`, `POST /verify-otp`, `POST /resend-otp` |
| `TestController` | `/api/test` | `GET /`, `GET /status`, `GET /s3` |

#### Authenticated Routes (JWT Bearer required)

| Controller | Base Path | Methods & Paths |
| --- | --- | --- |
| `ProjectController` | `/api/projects` | `GET /`, `GET /config`, `GET /check-tender-id`, `GET /{id}`, `POST /`, `PUT /{id}`, `DELETE /{id}`, `POST /{id}/locations`, `PUT /{id}/locations/{locationId}`, `DELETE /{id}/locations/{locationId}`, `POST /upload`, `GET /upload-history`, `GET /upload-history/{id}/export`, `GET /template`, `GET /export/excel` |
| `ProjectDocumentController` | `/api/projects` | `GET /{projectId}/documents`, `POST /{projectId}/documents/upload`, `GET /documents/download/{documentId}`, `DELETE /documents/{documentId}` |
| `RaBillController` | `/api/ra-bills` | `GET /`, `GET /active-projects`, `GET /default-rates`, `PUT /default-rates`, `GET /project/{projectId}`, `GET /project/{projectId}/next-template`, `GET /{id}`, `POST /project/{projectId}`, `PUT /{id}`, `DELETE /{id}`, `POST /{id}/upload`, `GET /{id}/download`, `DELETE /{id}/file` |
| `DashboardController` | `/api/tasks` | `GET /`, `POST /`, `PUT /{id}/status` |
| `TodoGoalController` | `/api/todos` | `GET /`, `POST /`, `PUT /{id}`, `PUT /{id}/toggle-done`, `DELETE /{id}` |
| `NotificationController` | `/api/notifications` | `GET /unread-count`, `GET /`, `PUT /{id}/read`, `PUT /{id}/unread`, `PUT /read-all`, `PUT /{id}/archive` (backed by `notification_user_mapping` & targeted WebSocket pushes) |
| `UserController` | `/api/users` | `GET /` (with `reportedToUserId` filter), `GET /managers`, `GET /check-username`, `GET /check-email`, `POST /`, `PUT /{id}` (enforces mandatory reporting hierarchy for non-`SUPER_ADMIN` roles), `PUT /theme` |
| `RoleController` | `/api/roles` | `GET /`, `GET /check-name`, `POST /`, `PUT /{id}` |
| `PermissionController` | `/api/permissions` | `GET /me`, `GET /user/{userId}`, `GET /roles/summary`, `GET /roles/matrix`, `PUT /roles/matrix`, `GET /role/{roleId}/matrix`, `PUT /role/{roleId}`, `GET /user/{userId}/matrix`, `PUT /user/{userId}` |
| `DepartmentMasterController` | `/api/department-masters` | `GET /` (authenticated dropdown), `GET /page`, `POST /`, `PUT /{id}` (`MASTER_DATA`) |
| `RefPersonMasterController` | `/api/ref-person-masters` | `GET /` (authenticated dropdown), `GET /page`, `POST /`, `PUT /{id}` (`MASTER_DATA`) |
| `RelatedToMasterController` | `/api/related-to-masters` | `GET /` (authenticated dropdown), `GET /page`, `POST /`, `PUT /{id}` (`MASTER_DATA`) |
| `SystemErrorLogController` | `/api/admin/error-logs` | `GET /` (`ERROR_LOGS:VIEW`), `DELETE /` (`ERROR_LOGS:DELETE`) |
| `EmailAdminController` | `/api/admin/email` | `GET /config`, `PUT /config`, `GET /quota`, `POST /test`, `GET /templates`, `POST /templates`, `PUT /templates/{id}`, `DELETE /templates/{id}`, `GET /logs` (`EMAIL_SETTINGS:*`, default `SUPER_ADMIN` only) |
| `DbBackupController` | `/api/admin/db-backup` | `GET /summary`, `GET /history`, `GET /config` (`DB_BACKUP:VIEW`), `PUT /config` (`DB_BACKUP:EDIT`), `POST /run-scheduled-now` (`DB_BACKUP:EXPORT` or `EDIT`), `GET /download`, `GET /history/{id}/download` (`DB_BACKUP:EXPORT`), `POST /restore` (`DB_BACKUP:UPLOAD`), `DELETE /history/{id}` (`DB_BACKUP:DELETE`) |
| `AppSettingsController` | `/api/settings`, `/api/public/app-settings` | Public `GET /api/public/app-settings`, `GET /api/public/app-settings/logo`; RBAC `GET /api/settings` (`SETTINGS:VIEW`), `PUT /api/settings`, `POST /api/settings/logo`, `DELETE /api/settings/logo` (`SETTINGS:EDIT`) |
| `TenderController` | `/api/tenders` | `GET /` (`PROJECTS:VIEW`), `POST /` (`PROJECTS:CREATE`) |
| `NewTenderController` | `/api/new-tenders` | `GET /` (`NEW_TENDERS:VIEW`, incl. Award % summary), `POST /` (`CREATE`), `PUT /{id}` (`EDIT`), `POST /{id}/award` (`EDIT`, promotes to `Projects`), `DELETE /{id}` (`DELETE`) |
| `DepositController` | `/api/deposits` | `GET /` (`DEPOSITS:VIEW`, filters + totals + alerts), `GET /alerts` (`DEPOSITS`/`DASHBOARD`/`PROJECTS:VIEW`), `PUT /project/{projectId}` (`DEPOSITS:EDIT`, syncs back to `Project`) |
| `ApprovalController` | `/api` | `GET /projects/{projectId}/approvals`, `POST /projects/{projectId}/approvals`, `PUT /approvals/{id}`, `DELETE /approvals/{id}` (returns `tenderAmount`, `additionalAmount`, `totalEstAmount`) |

### 3.3 Core Services

- **`RaBillService`**: Project bill summaries, global KPIs, configurable default % rates (`RaBillRateSettings` singleton), sequential next-bill template generation, server-side bill validation (Gross > 0, Tender Cost > 0, SD ≤ contract cost, total billed ≤ contract cost), and bill file upload/download/delete.
- **`ProjectExcelService`**: Streaming Apache POI Excel template download, bulk upload with row-level success/failure tracking (`ProjectUploadHistory` & `BulkUploadProjectsData`), master-data auto-resolution, and full/filtered Excel export.
- **`ProjectDocumentService`**: Project document upload/download/soft-delete stored in `file.upload-dir` with user/timestamp naming and collision suffixing.
- **`S3StorageService`**: AWS SDK v2 S3 client & presigner configured for path-style Neon Object Storage.
- **`DepartmentMasterService` / `RefPersonMasterService` / `RelatedToMasterService`**: CRUD, pagination, and lookup/get-or-create helpers resolving master IDs stored on `Project` (`department_name_id`, `ref_person_id`, `related_to_id`).
- **`PermissionService` & `RbacGuard` (`@Component("rbac")`)**: Resolves effective permissions (`PermissionDTO`: `pageActionId`, `pageName`, `routeUrl`, `actionName`, `isAllowed`, `source`) from `role_page_action_mapping` and 3-state `user_page_action_mapping` overrides (`Allow` / `Deny` / inherit). `SUPER_ADMIN` always retains full unrestricted access. Every protected controller endpoint enforces `@PreAuthorize("@rbac.can('PAGE', 'ACTION')")` returning HTTP `403 Forbidden` when denied. Also provides Role Matrix and User Override matrix read/save APIs.
- **`SystemErrorLogService`**: Persists HTTP `401`, `403`, `400`, and `500` errors with URI, exception type, message, and stack trace into `system_error_logs`.

### 3.4 Key Entities & Relationships

All tables live in schema `krs_schema`.

| Entity | Table | Key Relationships / Notes |
| --- | --- | --- |
| `Project` | `projects` | Master tender entity. Has `@OneToMany` to `ProjectLocation`, `RaBill` (ordered by `billSequenceNo, id`), `Approval`, `ProjectTimeLimit` (`location_id IS NULL`), and `@JsonIgnore ProjectDocument`. Includes computed `@Formula variancePct`. Uses explicit `@JsonCreator public Project() {}` for Jackson 3 compatibility. |
| `ProjectLocation` | `project_locations` | Sub-site/school under `Project` (`@JsonIgnore project`), with `startDate`, `closedDate`, `timeLimit`, and `@OneToMany timeLimitItems`. |
| `ProjectTimeLimit` | `project_time_limits` | Scope-wise duration items (`scope`, `duration`, `unit`, `sortOrder`) linked to either `Project` (overall) or `ProjectLocation` (sub-site). |
| `RaBill` | `ra_bills` | Checklist-extended RA bill linked to `Project` (`@JsonProperty(access = READ_ONLY)` + `@JsonIgnoreProperties` on `project`). Stores calculated amounts, per-bill rates, snapshots, withheld/release amounts, status, and attachment metadata. |
| `RaBillRateSettings` | `ra_bill_rate_settings` | Singleton row (`SINGLETON_ID`) storing default GST, RM, TDS, Labour Cess, CGST TDS, SGST TDS rates. |
| `Approval` | `approvals` | Project approval records (`@JsonProperty(access = READ_ONLY)` + `@JsonIgnoreProperties` on `project`). |
| `ProjectDocument` | `project_documents` | Soft-deletable (`isActive`) documents attached to a `Project`. |
| `ProjectUploadHistory` / `BulkUploadProjectsData` | upload tables | Tracks Excel import runs and per-row staging/error status. |
| `DepartmentMaster` / `RefPersonMaster` / `RelatedToMaster` | master tables | Normalized lookup tables referenced by ID from `projects`. |
| `DailyTask` / `TodoGoal` / `Tender` / `Construction` | operational tables | Daily tasks, personal/team todo goals, legacy tender/construction records. |
| `User` / `Role` / `PageMaster` / `ActionMaster` / `PageActionMapping` / `RolePageActionMapping` / `UserPageActionMapping` | RBAC & auth | Users (with `ThemeMode` via `ThemeModeConverter`), roles, and granular page/action permissions. |
| `Notification` / `NotificationUserMapping` | `notifications`, `notification_user_mapping` | Per-user mapped notifications with `title`, `priority`, `target_route`, `entity_type`/`entity_id`, `metadata_json`, `expires_at`, `is_read`, `is_archived`, `created_date`, `read_date` & performance indexes (replaces legacy `user_notification_reads`). New users never inherit old notifications. |
| `SystemErrorLog` | `system_error_logs` | Centralized server error audit log. |

### 3.5 Security, Exception Handling & Scheduler

- **`WebSecurityConfig`**: Stateless sessions, CSRF disabled, CORS via `app.cors.origins`, BCrypt password encoding, custom JSON `401`/`403` responses logged via `SystemErrorLogService`, and `AuthTokenFilter` added before `UsernamePasswordAuthenticationFilter`.
- **`GlobalExceptionHandler`** (`@RestControllerAdvice`): Handles `IllegalArgumentException` (`400`), `AccessDeniedException` (`403`), and general `Exception` (`500`, ignoring client-abort exceptions), logging each to `system_error_logs`.
- **`SchedulerConfig`**: Central `SchedulingConfigurer` registering the `taskScheduler` bean backed by `SimpleAsyncTaskScheduler` with Java 21 virtual threads (`app.scheduler.virtual-threads.enabled=true`), prefix `krs-vt-scheduler-`, graceful shutdown timeout, and error handler (falls back to `ThreadPoolTaskScheduler` when disabled). All `@Scheduled` jobs (`KeepAliveScheduler`, `DbBackupScheduler`) run on virtual threads.
- **`KeepAliveScheduler`**: Scheduled HTTP GET ping to `app.keepalive.url` every `app.keepalive.fixed-rate-ms` (default 10 min) after `initial-delay-ms` (default 1 min).

---

## 4. Database Schema Migrations (Liquibase)

Liquibase runs automatically on backend startup from `Backend/src/main/resources/db/changelog/db.changelog-master.xml` in `krs_schema`:

- `v1`–`v3`: Initial schema & admin password setup/fixes.
- `v4`–`v7`: Domain schema, extended tender fields, `project_locations`, admin credentials update.
- `v8`–`v10`: Notifications, audit columns, public notifications.
- `v11`–`v12`: Permission/RBAC system, `todo_goals`.
- `v13`–`v14`: Tender detail columns & domain table normalization.
- `v15`–`v17`: User theme preference, location start/closed dates, `project_documents`.
- `v18`–`v20`: Reordered `projects` columns, bulk upload history, `system_error_logs`.
- `v21`–`v25`: Master tables (`related_to`, `department`, `ref_person`), master ID column renames in `projects`, removed `sr_no`, added city/village/state to `department_master`.
- `v26`–`v28`: `NOT NULL` constraints on tender/dept, `tender_id` on `project_locations`, widened text columns.
- `v29`–`v30`: `project_time_limits` table and `location_id` column.
- `v31`–`v32`: Extended RA bill checklist columns and configurable RA bill rate settings.
- `v33`: Added `users.two_factor_enabled`, `email_config` (Brevo settings & 300/day limit), `email_templates` (table-based templates with `LOGIN_OTP` & `TEST_EMAIL` seeded with app logo), `email_otp_tokens`, and `email_logs`.
- `v34`: Updated default Brevo sender email in `email_config` to `sbkrs007@gmail.com`.
- `v35`: Upgraded `LOGIN_OTP` and `TEST_EMAIL` HTML templates with preheader text, email-safe responsive tables, framed application logo header, expiry pill, security tips box, and footer.
- `v36`: Seeded RBAC `action_master` (6 actions: `VIEW`, `CREATE`, `EDIT`, `DELETE`, `EXPORT`, `UPLOAD`), `page_master` (13 active modules), `page_action_mapping`, and default `role_page_action_mapping` grants for `SUPER_ADMIN`, `ADMIN`, and `USER` (idempotent).
- `v37`: Extended `projects` (`tf_dd_in_favour_of`, `emd_dd_in_favour_of`, `emd_status`, `emd_validity_date`, `emd_release_date`, `liability_period_years`, `withheld_status`, `withheld_release_date`) and `ra_bills` (`withheld_status`, `withheld_release_date`); created `new_tenders` (pre-award pipeline with `awarded_project_id`) and `project_deposits` (`EMD`, `RM`, `SD`, `ADDITIONAL_SD`, `WITHHELD` unique per project/type); seeded RBAC permissions for `NEW_TENDERS` (`/new-tenders`) and `DEPOSITS` (`/deposits`).

---

## 5. Frontend Architecture (Angular 17)

### 5.1 Environment, Constants & URL Configuration

- **`Frontend/src/app/utils/constant.ts`**:
  - `IS_LOCAL_ENVIRONMENT` toggles `API_BASE_URL` between `BACKEND_URLS.LOCAL` (`http://localhost:8081/api`) and `BACKEND_URLS.PRODUCTION` (`https://krs-backend-uv4l.onrender.com/api`).
  - `Constants` holds pagination defaults, theme values, app branding, project status/type options, time-limit units, master-data defaults/tabs, official contacts, credential share template, and HTTP/success messages.
- **`Frontend/src/app/utils/rest-url.ts`**:
  - `RestUrl` centralizes every backend endpoint path (`AUTH`, `USERS`, `ROLES`, `PERMISSIONS`, `PROJECTS`, `PROJECT_LOCATIONS`, `PROJECT_DOCUMENTS`, `PROJECTS_EXCEL`, `RA_BILLS`, `NOTIFICATIONS`, `TODOS`, `SYSTEM_ERROR_LOGS`, `DEPARTMENT_MASTERS`, `REF_PERSON_MASTERS`, `RELATED_TO_MASTERS`).

### 5.2 Routing & Navigation

All authenticated routes use `authGuard` and `permissionGuard` (checking `data: { page: Constants.PAGE_KEYS.* }` against `/api/permissions/me`, while the backend enforces `@PreAuthorize("@rbac.can(...)")`).

| Route | Component | Sidebar Section |
| --- | --- | --- |
| `/login` | `LoginComponent` | (Public) |
| `/dashboard` | `DashboardComponent` | Overview |
| `/new-tenders` | `NewTendersComponent` | Projects |
| `/projects` | `ProjectsComponent` | Projects |
| `/ra-bills` | `RaBillsComponent` | Projects |
| `/deposits` | `DepositsComponent` | Projects |
| `/approvals` | `ApprovalsComponent` | Projects |
| `/eot` | `EotComponent` | Projects |
| `/daily-tasks` | `DailyTasksComponent` | Field |
| `/completion` | `CompletionComponent` | Finance |
| `/admin/users` | `UserManagementComponent` | Admin & Audit |
| `/admin/roles` | `RoleManagementComponent` | Admin & Audit |
| `/admin/master-data` | `MasterDataComponent` | Admin & Audit |
| `/admin/error-logs` | `SystemErrorLogsComponent` | Admin & Audit |
| `/admin/email-settings` | `EmailSettingsComponent` (`SUPER_ADMIN` only) | Admin & Audit |
| `/settings` | `SettingsComponent` | Admin & Audit |

Default route `""` and wildcard `**` redirect to `/dashboard`.

*(Removed modules: `Site Visits` (`/visits`), `Hindrance` (`/hindrance`), `Material & Quality` (`/materials`), and `Payments` (`/payments`) were removed from the sidebar, routes, and component folders.)*

### 5.3 Services & Interceptors

- `AuthInterceptor` (`app.config.ts` DI interceptor): Attaches JWT Bearer token to outgoing requests.
- `LoadingInterceptor` + `LoadingService`: Tracks active HTTP requests globally (with `Constants.LOADING.SHOW_DELAY_MS` anti-flicker delay and `EXCLUDED_URL_PATTERNS` for silent polling/availability checks) and drives the centered global loading overlay in `app.component.html`.
- `KrsService`: Unified HTTP wrapper (`get`, `post`, `put`, `delete`) prefixing `RestUrl.API_BASE_URL`, handling success toasts, `401` logout/redirect, and error extraction/toasts.
- Domain services: `AuthService`, `ProjectService`, `RaBillService`, `MasterDataService`, `UserService`, `PermissionService`, `NotificationService`, `TodoService`, `SystemErrorLogService`, `ThemeService`, `ToastService`.

### 5.4 Shared Components

- **`RaBillChecklistModalComponent`** (`components/shared/ra-bill-checklist-modal/`): Pre-audit checklist modal supporting `create`, `edit`, and `view` modes, configurable default rates, GST/deduction auto-calculation, bill copy upload/download/remove, print/save PDF, and validation against project contract cost. Strips nested `project` before calling `createBill`/`updateBill`.

---

## 6. Key Business Rules & Workflows

1. **Tender Header Minimum Save Requirements (`ProjectsComponent` & `ProjectController`)**:
   - Minimum required fields to save a project (create or update) are **Department Name** and **Tender ID** (unique numeric ID), matching DB `NOT NULL` constraints (`v26`).
   - Frontend enforces this before calling the API, focuses Step 1, highlights missing fields inline, marks the Step 1 pill red, and displays toast messages from `Constants.MESSAGES.VALIDATION`.
   - Backend validates both fields in `ProjectController.validateProjectHeader(...)` using messages from `application.properties` (`app.messages.validation.*`), returning HTTP `400 Bad Request`.
2. **Indian Number Formatting (`en-IN`)**:
   - `app.config.ts` registers Angular `en-IN` locale (`LOCALE_ID = Constants.APP.LOCALE`), so every `number` and `currency` pipe displays Indian comma grouping (e.g., `2,79,80,700.00`, `1,00,000`).
   - Standalone directive `IndianNumberDirective` (`appIndianNumber`, `Frontend/src/app/directives/indian-number.directive.ts`) formats monetary inputs in Indian format on load/blur/programmatic update while keeping raw editing on focus and numeric `ngModel` values (applied across `ProjectsComponent` form & filter inputs, `RaBillChecklistModalComponent`, and `ApprovalsComponent`).
3. **Tender Cost & `+/-` Above/Below % Calculation (`ProjectsComponent`)**:
   - **Tendered Cost (After Negotiation)** is allowed to be **above**, **below**, or **equal to** **Estimated Tender Cost (EST. COST)** — saving is **not** blocked when negotiated cost exceeds estimate or when estimated cost is `₹0`.
   - Changing **Rate / Above Below % (`+/-`)** recalculates `tenderedCost = estimatedTenderCost * (1 + pct / 100)` (empty/NaN guards prevent unintended overwrites).
   - Changing **Estimated Tender Cost** or **Tendered Cost** recalculates `aboveBelowPercentage = ((tenderedCost - estimatedTenderCost) / estimatedTenderCost) * 100` (rounded to 2 decimals).
   - Rate color convention (consistent across both Projects list table and Step 2 form): **Above Estimate** = **Green** (`field-success-pill`, `cost-alert-success`, `variance-above`), **Below Estimate** = **Yellow/Amber** (`field-warning-pill`, `cost-alert-warning`, `variance-below`), **At Par** = **Blue/Neutral**, **Estimated Cost Not Set** = **Amber info**.
   - In `saveProject()`, read-only `raBills` and `approvals` collections are stripped from the payload; backend error messages surface via `KrsService`'s toast.
2. **Sub-Location Time Limits, Validation & MAX Rule**:
   - In the Add/Edit Location Sub-Site modal, **Block / Taluka**, **School ID**, and **School Name** are mandatory, and **Site Start Date** cannot be earlier than the project's **Work Order Date** (enforced on both frontend and backend); the **Asset Quantities & Work Scope** section has been removed.
   - Step 4 sub-sites table displays only `Block`, `School Name`, `Time Limit`, `Start Date`, `Closed Date`, `Actions`. (Project Detail Locations tab also omits `Head`.)
   - Each `ProjectLocation` can define multiple `ProjectTimeLimit` items (`scope`, `duration`, `unit`), start date, and auto-calculated closed date.
   - Overall project time limit and target completion date roll up using the maximum sub-site timeline.
3. **RA Bill Pre-Audit Checklist**:
   - Uses `tenderedCost` (falling back to `estimatedTenderCost`) as the base contract cost (`Cost of W.O.`).
   - When creating a new RA Bill, if `project.workCompletedAmount > 0` and `grossBillAmount` is unset, `grossBillAmount` pre-fills from `workCompletedAmount` and auto-calculates GST/deductions/net payment.
   - On **Final Bill** (`isFinalBill = true`), the **Withheld** row is hidden, `withheldAmount` is set to `0` and excluded from deductions (while **Withheld Release** remains shown). If the entered **Withheld Release** amount does not match the available withheld balance (`previousWithheldBalance`), a non-blocking amber warning row displays below it (`Constants.MESSAGES.VALIDATION.WITHHELD_RELEASE_*`).
   - Remarks label is simplified to **Remarks** (both in the modal and print view); the **DIST. ACCOUNT OFFICER** / **AUDIT OFFICER** signature footer row is removed.
   - Enforces Gross Bill Amount > 0, valid base contract cost > 0, Security Deposit ≤ contract cost, and cumulative billed amount ≤ contract cost.
   - Default percentage rates (`CGST`, `SGST`, `RM`, `TDS`, `Labour Cess`, `CGST TDS`, `SGST TDS`) persist in `ra_bill_rate_settings`.
4. **Master Data Normalization**:
   - Projects store IDs for Department, Ref Person, and Related To; display names are resolved on the backend (`resolveMasterDisplayNames`).
5. **Theme Preference**:
   - Light/Dark mode persisted per user via `PUT /api/users/theme` and applied via `data-theme="dark"`.

---

## 7. Known Technical Notes & Gotchas

- **Spring Boot `4.2.0-M1` / Jackson `3.1.5` Nested Deserialization:**
  When `Project` is cached in `ObjectMapper`, deserializing nested `@JsonIgnoreProperties`-annotated `Project` fields (`RaBill.project`, `Approval.project`) fails with `Cannot construct instance of 'com.krs.backend.models.Project'`. Prevented by:
  1. Explicit `@JsonCreator public Project() {}` in `Project.java`.
  2. `@JsonProperty(access = JsonProperty.Access.READ_ONLY)` on `RaBill.project` and `Approval.project`.
  3. Stripping nested read-only objects (`raBills`/`approvals` on project save; `project` on RA bill save) in the frontend.
- **`spring.jpa.open-in-view=false`:**
  Controller write/read endpoints returning entities with lazy collections must be annotated with `@Transactional` and initialize required associations (e.g., `ProjectController.initializeProjectAssociations`).
- **Offline Frontend Production Build:**
  `npm run build` (`ng build`) attempts to inline Google Fonts from `fonts.googleapis.com`; in offline environments, verify compilation using `npx ng build --configuration development`.
- **Render Docker Build & Maven Central Rate Limits (`429`):**
  Shared Render builder IPs can get rate-limited by `repo.maven.apache.org`. `Backend/Dockerfile` configures Google's GCS Maven Central mirror (`https://maven-central.storage-download.googleapis.com/maven2/`) for `central` only (leaving `spring-milestones` untouched) and caches Maven dependencies in a separate `COPY Backend/pom.xml` + `mvn dependency:go-offline` Docker layer before copying `Backend/src`.

---

## 8. Recent Updates Log

- **2026-12-31: RAB FDR Panel UI Redesign & Always-Visible Pagination**
  - Upgraded `rab-fdr-panel.component.{ts,html,css}` with KRS theme-aware styling (table card, clickable KPI filter cards, search icon + clear button, match counter pill, rich empty state, `<output for="rfAutoAmt">` a11y label, polished modal) and always-visible numbered pagination (`Rows per page: 10/25/50/100`, `Showing X–Y of Z · Page P of T`, `«`, `Prev`, page buttons, `Next`, `»`).

- **2026-12-31: Detailed Permission Audit Diffs & Live WebSocket Permission Sync**
  - Fixed `app.component.ts` WebSocket handler for `PERMISSIONS`/`ROLES`/`USERS` to pass `force = true` to `permissionService.loadMyPermissions(true)` (previously `loadMyPermissions()` returned cached empty `of([])` when already loaded, blocking live permission updates without page refresh).
  - Updated `PermissionService` & `PermissionController` (`saveRolePermissionsWithAudit`, `saveAllRolesPermissionMatrixWithAudit`, `saveUserOverridesWithAudit`) to return `PermissionSaveResult` (keeping `PermissionService` acyclic with zero `ActivityLogService` dependency) and persist exact Old → New permission diffs from `PermissionController` via `ActivityLogService.recordManualWithMeta(...)` (skipping the empty generic row via `ATTR_SKIP_HIERARCHY_NOTIF` while preserving live `PERMISSIONS,ROLES,USERS` WebSocket broadcasts).
  - Updated `/admin/activity-log` (`activity-log.component.ts`) to silently auto-refresh (debounced `500ms`) on all non-presence/non-notification `DATA_CHANGED` WebSocket events.

- **2026-12-31: Project Documents S3 Upload Audit & Hardening**
  - Audited end-to-end **Project Documents** upload/download/delete flow (`ProjectDocumentController`, `ProjectDocumentService`, `S3StorageService`, `projects.component.{ts,html}`). Confirmed Neon S3 bucket storage (`documents/` prefix, `s3://` reference, `25 MB` max).
  - Hardened `ProjectDocumentService` & `ProjectDocument`: switched timestamps to `AppTime.nowDateTime()` (`Asia/Kolkata` IST), added orphan S3/local cleanup if DB save fails after upload, reversed delete order (DB soft-delete first, then S3 delete), blocked downloads of soft-deleted documents, returned HTTP `404` on missing delete ID, and exposed transient `storageType` (`S3` / `LOCAL`).
  - Updated **Projects → Documents** UI (`constant.ts`, `project.service.ts`, `projects.component.{ts,html}`) with allowed-extension `accept` filter & validation, **Storage** badge (`Cloud (S3)` / `Server Local`), inline **Preview** button for PDF/image files (`?inline=true`), and shared `Constants.ICONS.DELETE` icon.

- **2026-12-31: RA Bills KPI Scope Sync (Active vs Completed Projects)**
  - Fixed `RaBillService.buildGlobalSummary(...)` so KPI totals (`Projects Billed`, `Total RA Bills`, `Total Gross Billed`, `Total Net Payment`, `Withheld Balance`) match the selected project scope: on `Active Projects`, completed projects are excluded from those KPIs (showing only active projects' bills/totals), while `allBillsCount` / `all*` totals keep the **All Submitted Bills** tab and its badge accurate (`ra-bill.service.ts`, `ra-bills.component.{ts,html}`). Also removed a duplicate `type="button"` on the `View Bills` button.

- **2026-12-31: Activity Log Full-Database Filter Options**
  - Replaced paginated `projectService.getAllProjects(200, 0)` in `/admin/activity-log` with `ActivityLogRepository.findDistinctProjects()` (`GROUP BY projectId` across all rows of `activity_logs`, including deleted projects and with zero pagination cap), returned as `projects` from `GET /api/admin/activity-logs/filters`.
  - Confirmed all filter dropdowns (`User`, `Tab / Module`, `Project`, `Action`), KPI aggregates, and search/date filters execute directly against the full database, and expanded search to also match `action`, `moduleKey`, and `browserDevice`.

- **2026-12-31: Activity Log Always-Visible Numbered Pagination**
  - Updated `/admin/activity-log` (`activity-log.component.{ts,html,css}`) so the server-side pagination bar is always visible below the table (even when `0` rows match), adding `First («)`, `Prev`, dynamic numbered page buttons (`visiblePages`), `Next`, `Last (»)`, `Page X of Y`, and `Rows per page` (`10 / 25 / 50 / 100`).

- **2026-12-31: Notification Drawer Single-Click Expand & Scroll Stability Fix**
  - Fixed unread notifications collapsing after the first click and causing scroll jumps (`app.component.{ts,html}`, `styles.css`). Root cause: `markAsRead` triggers a `NOTIFICATIONS` WebSocket event that previously replaced `this.notifications` with fresh objects lacking `isExpanded` and without `trackBy`, while the `Unread` tab immediately evicted the clicked card before reading.
  - Added `expandedNotifIds`, `stickyUnreadIds` (keeps clicked unread card visible while expanded in the `Unread` tab), `archivedNotifIds`, `pendingReadOverrides`, `trackByNotifId`, scroll-position preservation in `mergeIncomingNotifications(...)`, `overflow-anchor: none` on `.notif-list`, text-selection guard in `toggleNotification(...)`, and removed hover `translateY(-1px)` jitter.

- **2026-12-31: Single-Source Module Icon Sync (`KRS_ICONS` → `PAGE_ICON_URLS`)**
  - Extracted shared `KRS_ICONS` constant in `Frontend/src/app/utils/constant.ts` so `Constants.ICONS` and `Constants.RBAC.PAGE_ICON_URLS` literally reference one definition (zero hardcoded `assets/icons/` paths elsewhere in `Frontend/src/app`).
  - Wired shared PNG icons (with emoji fallback `<ng-template>` only for `APPROVALS`, `TIME_EXTENSIONS`, `DAILY_TASKS`, and `COMPLETION` until PNG files are added to `Frontend/Icon set/`) across **My Team → Alerts from [User] modal** (`my-team-drawer.component.{ts,html}`), **Role Management** overview chips, permission matrix (compare & focus modes), single-role permissions modal (`role-management.component.{ts,html}`, also removed duplicate `type="button"`), and **User Management** permissions modal (`user-management.component.{ts,html}`).

- **2026-12-31: List 6 Implementation (9 Modules & Urgent IST Fix)**
  - **IST Timezone Lock (`AppTime.java`, `BackendApplication.java`, `AppSettingsService.java`, `NewTenderService.java`, `date-time.util.ts`, `liability.util.ts`, `local-date-time.pipe.ts`)**: Forced `Asia/Kolkata` (`UTC+5:30`) globally on JVM startup, reminder countdowns, alerts, tasks, and activity logs; fixed tender submission countdown so `6:00 PM` deadlines show `"4 hrs left"` at `2:00 PM IST` and `"Submission Date Over"` immediately after `6:00 PM IST`; month-end clamping (`31-08-2026 + 6m = 28-02-2027`).
  - **Immutable User Activity Log (`v59_list6_requirements.sql`, `ActivityLog`, `ActivityLogService`, `ActivityLogController`, `RealtimeEventInterceptor`, `activity-log.component.*`)**: Read-only audit trail capturing user ID/name, IST timestamp, action, module, project/tender, record ID, browser/device, IP, and old/new field diffs; admin/super-admin `VIEW`-only RBAC (`ACTIVITY_LOG`, `/admin/activity-log`), no edit/delete endpoints, persists even when target records are deleted.
  - **SD First + 4 SD Types + BG / BG MM + EMD-to-SD + DLP Basis + Tender Negotiation (`Project.java`, `ProjectNegotiationRound.java`, `ProjectFinancialHelper.java`, `ProjectController.java`, `DepositService.java`, `NewTenderService.java`, `RaBillService.java`, `projects.component.*`, `deposits.component.*`, `dashboard.component.*`)**: Moved SD before Work Order in Step 3; added `sdMode` (`FDR` / `DD` / `ONLINE` / `BG`), `FULL_BG` / `BG_MM` (MM FDR auto-calculated and shown separately, never added to SD total), EMD-to-SD conversion with undo and balance SD, `sitePossessionDate` & `dlpCalculatedFrom` (`WORK_COMPLETION` / `WORK_ORDER` / `SITE_POSSESSION`), and multi-round Tender Negotiation preserving quoted values with `finalContractAmount` used across Dashboard Contract Value and RA Bills.
  - **RAB FDR & Department-Wise Release Rules (`DepartmentRabFdrRule.java`, `RabFdr.java`, `RabFdrService.java`, `RabFdrController.java`, `rab-fdr-panel.component.*`, `rab-fdr-rules-settings.component.ts`)**: Separate RAB FDR tracking with auto amount calculation, department-wise release rules in Settings, manual due date override, and 5 separate KPI totals (`Submitted`, `Pending Release`, `Released`, `Upcoming`, `Overdue`) on Dashboard, Deposits, and RA Bills without double-counting in SD/RM/project totals.
  - **Daily Tasks Assignment & Multi-Step Workflows (`TodoGoal.java`, `TodoGoalHistory.java`, `TodoGoalService.java`, `TodoGoalController.java`, `daily-tasks.component.*`)**: Added `assignedTo`, `assignedBy`, `taskStatus` (`Pending` / `In Progress` / `Completed` / `Waiting`), user-scoped visibility (admins see all), `Next Task` automatic handoff unlocked on completion, `workflowId` linking, early-unlock for admins, and full timestamped IST step history.
  - **List 6 PDF Gap Audit Fixes, Custom Icon Set, `GEMINI.md` Rule 5 & AI Training**:
    - Fixed `RaBillService` so `rabFdrEnabled = true` sets `rm5Percent = 0` (preventing double RM deduction); fixed `DashboardComponent.pendingTodos` to exclude waiting locked workflow steps (`isUnlocked === false`); added `'+0530'` IST display formatting to `new-tenders.component.html`; added Project filter dropdown to `/admin/activity-log`; added backend mandatory `Work Order Date` / `Site Possession Date` validation for new projects and DLP base-date checks in `ProjectController`; added SD mode, BG MM (separate MM FDR), `Site Possession Date`, `DLP Calculated From`, and full Tender Negotiation (`Negotiation Pending`, preserved Quoted, Final, Reduction) display in Project Detail view.
    - Copied all 20 custom PNG icons from `Frontend/Icon set` to `Frontend/src/assets/icons/`, registered them in `Constants.ICONS` (`constant.ts`), added `.krs-nav-icon-img` / `.krs-kpi-icon-img` / `.krs-hdr-icon-img` / `.krs-btn-icon-img` in `styles.css`, and integrated them across Sidebar navigation, Dashboard KPI cards, Deposits, RA Bills, and RAB FDR panel.
    - Added mandatory **Section 5** to `GEMINI.md` requiring RBAC permission enforcement, AI assistant training sync, IST timezone locking, and shared custom Icon Set usage on every change.
    - Trained `AiDbContextService` on all List 6 rules (`IST`, `finalContractAmount`, `SD modes` / `BG MM` separate, `EMD converted into SD`, `dlpCalculatedFrom`, `RAB FDR` separate totals via `RabFdrService`, `Daily Task` workflows, admin-only `ACTIVITY_LOG`), updated `projectCost` & `computeLiabilityEnd`, and blocked `activity_logs` in `AiAnalyticsQueryService`.
  - **Full-Codebase Recheck & AI Privacy/Training Completion**:
    - Fixed **AI task privacy/RBAC leak**: added `TodoGoalRepository.summarizePendingTodosForUser` & `findPendingTodosForUserBounded` so non-admin users asking the AI about tasks see only their own unlocked tasks (admins see all with assignee/status).
    - Added **`handleNegotiationIntent`**, **`handleSdModeAndEmdConversionIntent`**, **`handleActivityLogIntent`** (strict `ACTIVITY_LOG VIEW` check), and **status-filtered `handleRabFdrIntent`** (`overdue` / `upcoming` / `submitted` / `released` / `pending`) in `AiDbContextService`, backed by OOM-safe bounded queries in `ProjectRepository` (also updated `summarizeActiveProjects` & top-project sorts to use `COALESCE(finalContractAmount, tenderedCost, estimatedTenderCost)`).
    - Fixed missing `'+0530'` IST timezone offset on 2 submission timestamp displays in `dashboard.component.html`; added `rabFdrEnabled` checkbox ("skip RM deduction") in `ra-bill-checklist-modal.component.{ts,html}`; added `Negotiation Pending` pill badge and `finalContractAmount` display (with preserved Quoted subtext) in Projects list table; wired `Constants.ICONS` headers across `New Tender`, `Projects`, and `Settings`, plus new List 6 AI quick prompts in `constant.ts`.
  - **Local SonarQube Rule Cleanup (`java:S3358`, `Web:S6848`/`type="button"`)**:
    - Refactored nested ternaries into clean `if/else` blocks across `ProjectController.java`, `RaBillService.java`, `ProjectExcelService.java`, `AiAnalyticsQueryService.java` (also updated project cost display to use `getEffectiveContractAmount()`), and `AiAssistantService.java`.
    - Added explicit `type="button"` across 7 Angular HTML templates (`master-data`, `role-management`, `user-management`, `daily-tasks`, `ra-bills`, `ai-chat-drawer`, and 26 buttons in `projects.component.html`); verified zero empty catch blocks (`java:S108`), zero raw SQL concatenation, and zero CSS `-webkit-text-fill-color: transparent` violations.
  - **Proper DTO Architecture for `GET /api/projects` (`ProjectListItemDto.java`)**:
    - Replaced `entityManager.detach(p)` + manual lazy-collection nulling hacks in `ProjectController.getAllProjects` with an immutable **`ProjectListItemDto` Java `record`** projection (carrying all scalar + List 6 fields and resolved master display names) inside `@Transactional(readOnly = true)`. Prevents `LazyInitializationException` and accidental Hibernate dirty-checking permanently even when new `@OneToMany` relations are added.
    - Replaced `entityManager.detach(project)` in `RaBillService.buildNextBillTemplate` with `buildScalarProjectSnapshot(source)`, and added `@JsonIgnoreProperties` (including `"negotiationRounds"`) on `RaBill.project`, `Approval.project`, `RabFdr.project`, and `DailyTask.project`.
  - **Activity Log Page UI Redesign (`/admin/activity-log`)**:
    - Added OOM-safe `ActivityLogRepository.summarizeCounts()` JPQL aggregate surfaced inside `/api/admin/activity-logs/filters` (`summary: { total, created, updated, deleted }`).
    - Upgraded `activity-log.component.{ts,html,css}` with a 4-card KPI strip, quick IST date preset chips (`All Time`, `Today`, `Last 7 Days`, `Last 30 Days`), debounced live search, user avatar badges, color-coded action pills, diff-count chips, device chips, rich empty/loading states, responsive dark/light theme CSS variables, and a polished Old → New diff detail modal.
- **2026-12-30:**
  - **AI Provider Connection Hardening (`AiAssistantService`, `settings.component.html`):**
    - Added `sanitizeApiKey(...)` (strips surrounding quotes / accidental `Bearer ` prefix), `assertKeyMatchesSelectedProvider(...)` (clear error message when a saved key like `gsk_...` does not match a different selected provider like OpenRouter), `extractProviderErrorMessage(...)` (surfaces sanitized provider JSON `error.message` + HTTP 401/403/404/429 hints while redacting the API key), standard `Accept`/`User-Agent` headers + OpenRouter `X-Title`, and Gemini `supportedGenerationMethods` filtering (`generateContent` only).
    - Exposed `detectedProvider` (never the key) on `/api/ai/settings` so the **Settings** badge shows e.g. `Configured (DB · GROQ)`.
  - **Multi-Word All-Column Search, Typo Tolerance, `last N days`, Close Date & Last Updated (`AiSmartSearchService`, `AiAnalyticsQueryService`):**
    - Added **`AiSmartSearchService`** (OOM-safe parameterized JPA `CriteriaBuilder`, bounded `MAX_CANDIDATES = 25` + token-hit ranking) searching across **all descriptive columns & joined locations/projects** for Projects (`tenderId`, `packageNo`, `noticeNo`, `workOrderNumber`, `nameOfWork`, `refPerson`, `relatedTo`, `remarks`, dept IDs, `schoolName`, `villageName`, `district`, `taluka`, `block`, `head`), RA Bills (`raBillNumber`, `nameOfAgency`, `billCheckPersonName`, `remarks`, `status`, joined project), New Tenders, and Deposits.
    - Added shared `normalizeTypos(...)` handling common typos (`hostol`→`hostel`, `colosed`→`closed`, `descnding`→`descending`, `ascnding`→`ascending`, `updt`→`updated`, `tendr`→`tender`, `depost`→`deposit`, `withold`→`withheld`, `sercha`→`search`, etc.).
    - Upgraded `AiAnalyticsQueryService` with **`last N days`** / `past N days`, **`close date` / `closed date` / `completion date`** (`completionDateActual`), **`last updated` / `updatedAt`** (defaulting singular `"last updated ..."` to `LIMIT 1`, displaying timestamps in the user's timezone), and `LocalDateTime` range filtering.
  - **Safe Dynamic SQL-Style Query & Analytics Engine (`AiAnalyticsQueryService`):**
    - Added **`AiAnalyticsQueryService`** using **parameterized JPA `CriteriaBuilder`** (never executing raw user SQL strings; strict module/column allowlists + `VIEW` RBAC check + blocks credential/system tables like `users`, `ai_settings`, `email_otp_tokens`, `email_config`, `db_backup_config`, `roles`).
    - Supports **`SUM`, `AVG`, `MIN`, `MAX`, `COUNT`**, **`GROUP BY`**, **`DISTINCT`**, **`ORDER BY ... ASC | DESC`**, **`LIMIT` / `OFFSET` / `page N`**, **`BETWEEN`** (dates, years & Indian-unit amounts), date/year filters (`this month`, `last month`, `this year`, `last year`, `20xx`), and numeric thresholds (`above 50 lakh`, `below 2 crore`, `> 10k`) executed natively inside PostgreSQL (`setFirstResult` / `setMaxResults`, OOM-safe at 1 Cr+ scale) across `ra_bills`, `projects`, `project_deposits`, `new_tenders`, `approvals`, and `todo_goals`.
    - Wired into `AiDbContextService.answerBuiltIn(...)` and added `Withheld balance?` / `SUM, AVG, MIN, MAX RA bills` quick prompt chips in `constant.ts`.
  - **AI Assistant Focused Deposit/Balance Replies & Copy Full Chat:**
    - Added DB-level `summarizePositiveByTypes` (incl. `receivedCount` / `pendingCount`) & `findPositiveByTypesBounded` in `ProjectDepositRepository` so specific queries return **tailored status-filtered replies** — e.g., `"total Withheld Balance"` (full summary + all rows), `"pending Withheld Balance"` (pending total + pending count + pending rows only), and `"Received Withheld Balance"` (received total + received count + received rows only); fixed `!containsAny(q, "balance")` trap in `detectDepositStatusMode`. Works identically for `SD`, `Additional SD`, `First RM`, `Last RM`, `RM`, and `EMD`. Focused `"SD / RM alerts?"` responses; prevented `"Sub-site time limits?"` from duplicating the Projects table; and guarded `GENERIC_MODULE_WORDS` against words like `need` / `balance`.
    - Added **`📋 Copy Chat`** button in the `AiChatDrawerComponent` header to copy the full conversation transcript (with speaker labels, source badges, and timezone) in one click.
  - **Excel Import, Upload & Export Audit Fixes (`NewTenderExcelService`, `ProjectExcelService`, `NewTenderRepository`, `projects.component.ts`):**
    - **`NewTenderExcelService`:** Replaced unbounded `findAll()` duplicate lookup with batched `NewTenderRepository.findExistingTenderIdsLower(...)` (OOM-safe), added empty-worksheet/empty-data guards, enabled `FormulaEvaluator` for formula cells, and expanded accepted date/date-time formats (`dd/MM/yyyy`, `d/M/yyyy`, `dd MMM yyyy`, `yyyy-MM-dd HH:mm:ss`, `dd/MM/yyyy HH:mm`).
    - **`ProjectExcelService`:** Fixed **`FAILED` upload history rollback bug** by persisting failure records inside `PROPAGATION_REQUIRES_NEW` (`TransactionTemplate`); made duplicate Tender ID checks **case-insensitive**; prevented creating master-data records for invalid/duplicate rows; fixed Excel date-serial **timezone day-shift** by reading `cell.getLocalDateTimeCellValue().toLocalDate()`; and converted `exportProjectsToExcel` from `findAll()` to paged `PageRequest.of(page, 200)` streaming with `entityManager.clear()`.
    - **`projects.component.{ts,html}` & `new-tenders.component.html`:** Added `.xlsx`/`.xls` extension check and cleared `input.value` in `onExcelFileSelected` so re-selecting an edited file triggers `(change)`; unified toolbar Upload/History/Export/Template button icons across `/projects` and `/new-tenders` with crisp inline SVG icons matching the Export button style.
  - **AI Assistant OOM-Safe DB-Level Aggregation, Bounded Queries & `v58_ai_query_indexes.sql`:**
    - Replaced **all** unbounded `findAll()` scans in `AiDbContextService` (and its `DepositService` / `NewTenderService` helpers) with **parameterized JPQL `COUNT` / `SUM` / `GROUP BY` / `WHERE` / `PageRequest.of(0, N)` queries** across `ProjectRepository`, `ApprovalRepository`, `NewTenderRepository`, `RaBillRepository`, `ProjectDepositRepository`, `ProjectDocumentRepository`, `TodoGoalRepository`, `DailyTaskRepository`, `UserRepository`, and `DbBackupHistoryRepository`.
    - Added dynamic **record-limit extraction** (`extractRequestedLimit`, e.g., `"latest 2 projects"`, `"top 3 bills"`, `"show 2 pending tenders"`) clamped to `[1, 25]` so PostgreSQL returns **only the requested rows** (preventing `OutOfMemoryError` at 1 Cr+ row scale).
    - Added Liquibase `v58_ai_query_indexes.sql` (registered in `db.changelog-master.xml`) with composite, partial, and expression sort indexes for fast DB-level ranking, deposit filtering, approvals aggregation, and pending task counts.
  - **AI Assistant User-Timezone Accuracy, Full KRS Table Training & Drawer UI Upgrade:**
    - Added safe user IANA `timeZone` support end-to-end (`AiAssistantService.ts` sends `Intl.DateTimeFormat().resolvedOptions().timeZone` on `POST /api/ai/chat` → `AiAssistantController` → `AiAssistantService.resolveUserZone(...)` → `AiDbContextService`, `NewTenderService.getSubmissionReminders(boolean, ZoneId)`, and `DepositService.getActiveLiabilityAlerts(ZoneId)`). Fixes UTC vs local-timezone countdown drift (e.g., tender deadlines & server-stored timestamps now convert accurately to the user's system timezone).
    - Upgraded **`AiDbContextService`** to cover **all KRS modules** (RBAC-filtered, zero secrets): `projects` + `project_locations` (sub-sites, approved approval extensions & 120d/project-level fallback time-limit alerts matching Dashboard), `approvals` (Manjuri / Additional amounts & Total EST = Contract + Additional), `new_tenders` (Award %, Not Submitted, Not Awarded · EMD Pending ₹, L-2/L-3 position), `project_deposits` (> ₹0 breakdown by type, filtered deposit rows for Withheld/SD/RM/EMD/Pending/Received + SD/RM alerts), `ra_bills`, `todo_goals` (**fixed `0 Pending` bug** by calling `findActiveTodos(null)` and splitting Due Today / Overdue / Upcoming) + `daily_tasks`, `department_masters`/`ref_person_masters`/`related_to_masters`, `users`, `db_backup_history`/`db_backup_config`, `system_error_logs`, and `email_logs`/`email_templates`. Uses cached word-boundary matching (`containsWord`) to prevent false-positive substring triggers (`rm`/`sd`/`wo`/`ra`), deduplicated `STOP_WORDS` / `GENERIC_MODULE_WORDS` sets (fixes startup `Set.of` duplicate crash), deep entity lookup across Projects (with individual RA Bills & Deposits tables), New Tenders (incl. work name/dept/position), and RA Bills, ranking queries (`highest`/`lowest`), status filters (`Running`/`Completed`/`Delayed`/`Hold`/`Not Started`), time/date answers, and KRS business-rule prompting for external LLMs.
    - Upgraded **`AiChatDrawerComponent`** (`ai-chat-drawer.component.{ts,html,css}`, `constant.ts`) with a live detected **System Timezone pill**, permission-filtered **2-column Starter Cards** on new chats, italic inline Markdown support, live character counter, expanded quick prompts, and slim custom scrollbars.
  - **Login Page Arrow Icon Bug Fix & UI Polish (`login.component.{ts,html,css}`):**
    - Fixed the broken hollow white square icon next to **Sign In** (and Forgot Password / OTP / Success buttons) caused by a CSS class collision between `login.component.css` `.btn-icon` and the global `.btn-icon` button border/padding rule in `styles.css`; renamed the inline arrow SVG class to `.btn-arrow-icon` with explicit borderless styling.
    - Upgraded the **Brand Panel** with live `organizationTitle` pill badge from `AppSettingsService`, non-cropping `object-fit: contain` logo frame, layered radial gradient backdrop, and a compact mobile brand header under `900px` (keeping the brand panel clean without feature highlight cards).
    - Polished the **Sign In Card** with balanced spacing (removed fixed empty `min-height` gap below the submit button), visible input borders & clean Light/Dark `:-webkit-autofill` styling, `autocomplete="current-password"`, `height: 100vh; overflow-y: auto` on `.login-wrapper` to prevent vertical clipping, and refined button gradient/shadow/hover states.

- **2026-12-29:**
  - Implemented **RBAC-Filtered AI Assistant Chatbox & Settings Config** (Liquibase `v55_create_ai_assistant_settings.sql`):
    - Added singleton `krs_schema.ai_settings` (+ `v56_ai_settings_dynamic_provider.sql` `custom_base_url`), per-user `ai_chat_sessions` / `ai_chat_messages` (`v57_create_ai_chat_history.sql`), `AiSettings`, `AiChatSession`, `AiChatMessage`, repositories, `AiDbContextService` (strictly read-only, secret-free DB context with resolved department names, deterministic Indian `₹` formatting, specific project/tender lookup, Markdown tables, filtered by caller's active `VIEW` permissions + smart built-in fallback query engine), `AiAssistantService` (generic multi-AI adapter supporting `AUTO` key-prefix detection, `BUILT_IN`, `GROQ`, `GEMINI`, `OPENROUTER`, `OPENAI`, `ANTHROPIC`, `XAI`, and `CUSTOM` SSRF-safe HTTPS OpenAI-compatible endpoints, plus live `/models` discovery, unsaved-key testing, and owner-verified chat history CRUD), and `AiAssistantController` (`GET /api/ai/status`, `POST /api/ai/chat`, `GET/DELETE /api/ai/sessions`, `GET /api/ai/sessions/{id}/messages`, `DELETE /api/ai/sessions/{id}`, `GET /api/ai/settings`, `SUPER_ADMIN`-only `PUT /api/ai/settings`, `POST /api/ai/settings/test`, `POST /api/ai/settings/models`). Excluded `/api/ai/` from `RealtimeEventInterceptor`.
    - Added **AI Assistant** sparkle icon button in the top header bar (between Sound Mute and Notifications Bell, toggled live via `APP_SETTINGS` WebSocket), upgraded **`AiChatDrawerComponent`** (`640px` wider drawer with `⤢` expand to `900px`, **Chat | History** tabs with search, reopen, single delete, and Clear All, safe Markdown tables/headings/bullets/inline-code renderer, per-message Copy button, wrapped quick prompt chips, and Light/Dark Mode), and **`AI Assistant`** configuration tab/card inside `/settings`.
  - Implemented **Remember Me & Email OTP Forgot Password Flow** (Liquibase `v54_password_reset_otp_template.sql`):
    - Added `email_otp_tokens.purpose` (`LOGIN` vs `PASSWORD_RESET`, indexed) and seeded Gmail-styled **`PASSWORD_RESET_OTP`** template in `krs_schema.email_templates` (with white-framed live logo badge, `{{ORG_TITLE}}`, 3-step guide, and security reminder; redacted in `email_logs` and protected from deletion/deactivation alongside `LOGIN_OTP`).
    - Updated `EmailService.buildMergedVariables(...)` to pull live `APP_NAME`, `ORG_TITLE`, and cache-busted custom uploaded `LOGO_URL` (`app.public.backend-url` + `/api/public/app-settings/logo?v=<epoch>`, falling back to `app.email.logo-url`) directly from `app_settings`; updated `EmailSettingsComponent` previews, brand card, and template editor to use the same live `AppSettingsService` logo/name/org title and react instantly to WebSocket `APP_SETTINGS` updates.
    - Added `JwtUtils.generatePasswordResetToken(...)` (10-minute TTL, `purpose=PASSWORD_RESET`, `pwdfp` single-use enforcement; explicitly rejected by `AuthTokenFilter` so reset tokens cannot authenticate API calls).
    - Added `OtpAuthService` password-reset methods (`createAndSendPasswordResetOtp` with uniform anti-enumeration response, `verifyPasswordResetOtp`, `resendPasswordResetOtp`, `resetPasswordWithToken` enforcing strong password rules), `AuthController` endpoints (`POST /api/auth/forgot-password/{request,verify-otp,resend-otp,reset}`), and rate-limiting (`5/min` per IP) in `AuthRateLimitFilter`.
    - Wired **Remember Me** (`AuthService.saveToken(token, rememberMe)` using `localStorage` vs `sessionStorage` + remembered username only, never password) and the 4-step **Forgot Password** flow (request → 6-digit OTP verify → new password with live strength checklist → success & Back to Sign In) in `LoginComponent`.
  - **Live Browser Page-by-Page UI Test & Angular Dark Mode / Overflow Fixes** (tested all 16 routes + Notifications & My Team drawers in Light & Dark Mode on `https://krs-construction.vercel.app`, `0` HTTP `4xx`/`5xx` API errors):
    - Converted bare `[data-theme="dark"]` selectors across **10 component CSS files** (`dashboard`, `master-data`, `role-management`, `user-management`, `daily-tasks`, `deposits`, `login`, `new-tenders`, `projects`, `settings`) to `:host-context([data-theme="dark"])` so Angular view encapsulation properly applies Dark Mode surfaces & contrast (fixing white KPI cards on Dashboard, dark `Edit` buttons on Master Data, etc.).
    - Excluded `/users/my-team` and `/users/theme` from the global loader overlay (`Constants.LOADING.EXCLUDED_URL_PATTERNS`).
    - Fixed **RA Bills** orphan 6th KPI card (`3 × 2` grid), **Database Backup** & **System Error Logs** horizontal table overflow so `DATE & TIME` / `ACTIONS` stay visible at `1354px`, **Dashboard** Work Orders row-3 bottom clipping & responsive stacking under `1120px`, **Settings** dark-mode sound emoji contrast, **New Tender** `Award` button wrapping & Spacebar scroll, **Projects** `Tender ID` filter placeholder & stale `"stored in local folder"` label, **User Management** `badge-reports-to` wrapping, and **Email & 2FA** tip spacing.
  - **Full-Stack DB Index, Security, Bug & UI Audit Pass (Liquibase `v53_performance_indexes.sql`)**:
    - **Database Performance (`v53_performance_indexes.sql`, `application.properties`):** Added 50+ missing B-tree, partial, composite, and case-insensitive indexes across RBAC mappings, `users`, `roles`, master tables, `projects`, `project_locations`, `project_time_limits`, `project_documents`, `ra_bills`, `approvals`, `project_deposits`, `new_tenders`, `daily_tasks`, `todo_goals`, `bulk_upload_projects_data`, `project_upload_history`, `system_error_logs`, `email_logs`, `email_templates`, `email_otp_tokens`, and `db_backup_history`; dropped 4 redundant indexes; added `spring.jpa.properties.hibernate.default_batch_fetch_size=50`.
    - **Backend Security & Correctness Fixes:** Restricted `PUT /api/permissions/**`, `POST /api/admin/db-backup/restore`, and `GET /api/test/s3` (now cleans up its temp object) to `SUPER_ADMIN`; protected `SUPER_ADMIN` accounts from modification by non-`SUPER_ADMIN` actors in `UserController`; blocked renaming other roles to `SUPER_ADMIN` and duplicate role names in `RoleController`; reset entity IDs (`setId(null)`) on create endpoints; enforced `isActive` check in `AuthTokenFilter`; enforced HTTPS `api.brevo.com` allowlist (SSRF fix), HTML-escaped email template placeholders, redacted live `OTP_CODE` from `email_logs.body_html`, protected `LOGIN_OTP` from deactivation, and bounded `EmailConfig` settings in `EmailService`; blocked reuse of consumed OTP tokens and checked `isActive` in `OtpAuthService`; blocked dangerous SQL DDL/DCL commands (`COPY`, `CREATE FUNCTION`, `DO`, `GRANT`, `REVOKE`, `ALTER ROLE`, `DROP SCHEMA`, etc.) during restore in `DbBackupService`; added upload extension allowlists, safe `inline` checks, and CRLF header sanitization across document/RA bill/backup downloads; neutralized Excel formula injection (`=`, `+`, `-`, `@`, `\t`, `\r`) in `ProjectExcelService` & `NewTenderExcelService`; hard-capped `AuthRateLimitFilter` map size; clamped pagination `limit`/`size` (`[1, 200]`); fixed `villageName` crash and duplicate `count(spec)` in `ProjectController`, `safeLimit` bug in `RoleController`, multi-row `findByApiPrefix` bug + relative-route validation in `NotificationController`, and removed `updatedBy` from public `/api/public/app-settings`. Stopped flooding `system_error_logs` with unauthenticated `401` stack traces.
    - **Frontend UI, Theme, Icons, Auth & Accessibility Fixes:** Fixed undefined `var(--card)` → `var(--white)` in `settings.component.css`; converted `master-data.component.css` from hardcoded dark-only variables to light/dark theme variables; fixed dark-mode contrast in `approvals.component.css` & `projects.component.css` (`.autocomplete-dropdown`); replaced all 11 invisible Font Awesome `<i class="fas ...">` icons in `projects.component.html` with native symbols/emojis; fixed orphan 6th KPI card in `new-tenders.component.css` (`3 × 2` grid); added global `.table-responsive`, `.text-center`, `.text-right`, `.btn-icon`, fixed dark `tr:hover`, removed global `.card:hover` bounce, and made `.global-toast` responsive on mobile (`styles.css`); fixed `login.component.{html,ts}` placeholder clipping, password-eye `aria-label`, `Forgot Password?` button, and `ngOnDestroy` cleanup; fixed `AuthService` base64url JWT decoding + `exp` check + scoped logout (preserving theme & sound prefs); excluded OTP `401`s from forced logout in `KrsService`; fixed `MyTeamDrawerComponent` Escape-lock on prefs error and clarified `Mute Row`/`Enable Row`; replaced weak `Math.random()` password generator with `crypto.getRandomValues` CSPRNG; added `'noopener,noreferrer'` + popup-blocker feedback on file previews; removed fake hardcoded Dashboard fallback values (`WO-2026-*`, `₹3,50,00,000`, etc.); fixed `(keydown.escape)` modal closures, stale `13` → `16` page fallback, missing emoji variation selectors (`🏗️`, `⏱️`), `Mark all read` visibility, `/notifications/module-rules/meta` loader exclusion, `Narenra` typo, and `50MB` → `25MB` upload label.
  - Expanded **Notification Sounds (6 → 12)** & Redesigned **`/settings` System Settings Page** (`AppSettingsService.java`, `constant.ts`, `notification-sound.service.ts`, `settings.component.{ts,html,css}`):
    - Added 6 new synthesized Web Audio API chimes (`GLASS_CHIME`, `BRIGHT_DING`, `SONAR_PULSE`, `HAPPY_CHORD`, `SOFT_KNOCK`, `EXECUTIVE_ALERT`) alongside all 6 existing keys (`CLASSIC_CHIME`, `SOFT_PING`, `BELL_RING`, `DIGITAL_POP`, `WARM_MARIMBA`, `GENTLE_DROP`), with instant auto-preview on card click (no separate Test button).
    - Redesigned `/settings` with quick-section filter/jump pills (`All Sections`, `Branding & Login`, `Notification Sound (12)`, `RA Bill Rates`), section icon headers, live active-sound chip, logo status badge, symmetrical **`4 × 3`** Notification Sound grid (zero orphan cards, emoji icons, `Selected` pill), compact **RA Bill Rates KPI strip** (`Total GST`, `Total GST TDS`, `Standard Deductions`), symmetrical **`4 × 2`** RA Bill Rates grid with live summary tile, neutralized `.card:hover` shift, full light/dark WCAG contrast (`/* NOSONAR */`), and full accessibility attributes.
  - Post-scan fixes across `v50`–`v52`:
    - `TeamNotificationPreferenceService.buildDynamicPageCatalog()` now prioritizes root module rules (`pathContains` blank) and shortest `apiPrefix`, so modal rows show clean names (`Project`, `Tender`, `Database Backup`, `Email & 2FA Settings`) instead of sub-resource labels (`Site Location`, `Backup Schedule`).
    - `UserController.notifyRoleAndHierarchyChanges()` now tracks `rawNewChainIds` separately from muted filtering and applies `teamPrefService.shouldNotify(...)` to `oldChainRecipients`, preventing muted managers from still receiving team-move alerts.
    - `notification-route.util.ts` `findRuleByRoute(...)` now prefers root rules when no `tab=` parameter is present so `/projects?openId=33` resolves to **`Open Project →`** (`🏗️`) instead of **`Open Locations →`** (`🏫`).
  - Implemented **Per-Manager × Per-Member Notification Preferences in My Team** (Liquibase `v52_create_team_notification_preferences.sql`):
    - Added `krs_schema.team_notification_preferences` (`manager_user_id`, `member_user_id`, `mute_all`, `page_key`, `action_type` `CREATE`/`UPDATE`/`DELETE`/`ALL`, `is_enabled`) — stores **muted overrides only** so default (no rows) means **all notifications enabled** for every child/sub-child, including any future modules added to `notification_module_rules`.
    - Added `TeamNotificationPreference`, `TeamNotificationPreferenceRepository`, `TeamNotificationPreferenceService`, and endpoints `GET`/`PUT /api/users/my-team/{memberId}/notification-prefs` (verifying `memberId` belongs to caller's reporting sub-tree, `403` otherwise).
    - Filtered each ancestor manager independently inside `ActivityHierarchyNotificationService.dispatchToManagers(...)` and `UserController` user/role/hierarchy alerts — so muting a subordinate affects **only that manager**, leaving other managers in the chain untouched.
    - Added per-member `🔔` / `⚙️` / `🔕` alert button & dynamic **Page × Action Matrix modal** directly inside `MyTeamDrawerComponent` (loaded live from `notification_module_rules`).
  - Made **Notification, WebSocket Topic, Audit Entity & Frontend Routing 100% DB-Driven (Zero Static Module Lists)** (Liquibase `v51_fully_dynamic_notification_rules.sql`):
    - Extended `krs_schema.notification_module_rules` with `path_contains`, `target_route_template`, `page_key`, `ws_topics`, `entity_name`, `is_singleton`, `action_verb_override`, and `priority_override` (with unique index on `(api_prefix, COALESCE(path_contains, ''))`).
    - Removed hardcoded `TOPIC_RULES` from `RealtimeEventInterceptor.java`, hardcoded `ENTITY_MAPPINGS` from `AuditSnapshotService.java` (now resolves JPA entities dynamically from `entityManager.getMetamodel()`), hardcoded sub-section/deep-link/verb/priority checks from `ActivityHierarchyNotificationService.java` (with dynamic fallback rule builder for brand-new `/api/<module>` routes), and hardcoded `ROUTE_PAGE_RULES` / `buildActionLabel` from `notification-route.util.ts` (now hydrated from authenticated `GET /api/notifications/module-rules/meta` on login).
  - Moved **Notification Module Rules to Database Table (`krs_schema.notification_module_rules`) & Upgraded Notification Drawer UI** (Liquibase `v50_create_notification_module_rules.sql`):
    - Replaced hardcoded `MODULE_RULES` list in `ActivityHierarchyNotificationService.java` with DB entity `NotificationModuleRule` + `NotificationModuleRuleRepository` (cached with 60s TTL, longest-prefix matching, dynamic `deep_link_param`, per-module `is_enabled` and `notify_full_chain` toggles).
    - Added `SUPER_ADMIN`-only management endpoints `GET/POST/PUT /api/notifications/module-rules` in `NotificationController.java` with automatic cache reload (`refreshRules()`).
    - Redesigned the Notification Bell Drawer cards (`app.component.html`, `styles.css`): wider `460px` drawer, crisp `ADDED`/`UPDATED`/`DELETED` + module badges, expand-hint indicator, bordered zebra-striped mini diff table (`Field | Old → New` / `Value` / `Removed Value`), actor tag + local relative timestamp, and styled pill `Open ... →` action button.
  - Upgraded **Full Reporting-Chain Notifications & Non-Technical Human-Friendly Messages** (`AuditSnapshotService.java`, `ActivityHierarchyNotificationService.java`, `UserController.java`, `notification-route.util.ts`, `notification-context-banner.component.ts`, `app.component.html`):
    - Notifications now propagate all the way up the full reporting root chain (direct manager + grandparent + all ancestors up to root) for **all** module CRUD actions, **Tasks** (`/api/tasks` & `/api/todos`), **user creation**, and **role / reporting-manager changes** (`UserController` now reuses `ActivityHierarchyNotificationService.collectReportingChain(...)`).
    - Replaced developer jargon in notification titles/messages/diff tables with plain-English formatting: hides internal fields (`id`, `archivedToNewTender`, `savedProjectId`, `awardedProjectId`, `isActive`, etc.), shows singular titles (`New Project Added by ...`, `Task Deleted by ...`), quotes real record names/task text instead of raw `#ID`s, formats booleans as `Yes`/`No`, dates as `dd MMM yyyy`, amounts in Indian Rupee format (`₹69,53,787`), percentages with `%`, DLP as `18 months`, orders business-critical fields first, routes `/api/todos` straight to `/daily-tasks` (`Open Tasks →`), and renders friendly `ADDED`/`UPDATED`/`DELETED` pills.
  - Implemented **List 5 Requirements (28-12-2026)**:
    - **Tender Submission Reminders — Tender ID & Package / Notice No.** (`NewTenderService.java`, `new-tender.service.ts`, `new-tenders.component.html`, `dashboard.component.html`): added `packageNo`, `noticeNo`, and `packageOrNotice` to reminder payloads; displayed `Tender ID: <id | Not entered> | Package / Notice No.: <pkg | Not entered> – Last Date: <dd-MM-yyyy, hh:mm a>, <time left>` across **New Tender** reminders, **Dashboard** `LAST DAY TODAY` banner, **Dashboard** `⚡ Alerts`, and **Dashboard** Submission Status table; made reminder rows clickable to open that exact tender.
    - **Unified `Defects Liability Period (DLP) – Months`** (Liquibase `v49_liability_period_months.sql`, `Project.java`, `ProjectController.java`, `DepositService.java`, `ProjectExcelColumn.java`, `ProjectExcelService.java`, `AuditSnapshotService.java`, `liability.util.ts`, `project.service.ts`, `deposit.service.ts`, `projects.component.{ts,html}`): consolidated the duplicate `Liability Period (Years)` (removed from Status & Remarks) and `Defects Liability Period (DLP)` fields into a single editable **`Defects Liability Period (DLP) – Months`** numeric field inside **Work Order & SD** with live auto-calculated **Liability End Date** (`completionDate + months`) and **Time Remaining**; safely migrated existing years/text values to integer months; clearing DLP months on edit properly clears `dlp_ended_on` and legacy fields (no stale resurrection); updated Deposit/SD/RM alerts and Excel column header (`Defects Liability Period (DLP) – Months`) + import/export sync.
- **2026-12-28:**
  - Implemented **My Team Recursive Hierarchy & Live Presence Drawer** (Liquibase `v48_add_user_last_seen_at.sql`):
    - Added `krs_schema.users.last_seen_at` + index (`User.java`), `RealtimeTopic.PRESENCE` (always-allowed signal), `RealtimeEventService.isUserOnline(...)` + async `last_seen_at` updates & `PRESENCE` broadcasts on WebSocket connect/disconnect, and `GET /api/users/my-team` (`UserController.java`) returning only the authenticated user's recursive reporting tree (`id`, `username`, `roles`, `online`, `lastSeenAt`, `directCount`, `totalDescendants`, `children` — cycle-safe, online-first sorting, zero emails/passwords leaked).
    - Added **`My Team`** button in the top header beside `● Live` (`RestUrl.USERS_MY_TEAM`, `Constants.WEBSOCKET.TOPICS.PRESENCE`, `MyTeamService`, `MyTeamDrawerComponent`, `app.component.{ts,html}`, `styles.css`), automatically hidden when `totalReports === 0` (and closing the drawer if reports drop to `0`), showing color-coded initial avatars with live pulsing status dots, `Active now` vs inline **`Last live: dd MMM, hh:mm a`** + relative badge (`5m ago`, `3h ago`) in browser local timezone (with `Not seen yet` fallback for users who haven't connected since `v48`), `Expand`/`Collapse` all toggle, child counts `(1)`, `(2)`, offline sorting by most recent `last_seen_at`, silent background refresh, `Escape` dismissal, and `last_seen_at` stamping on both login (`AuthController.buildJwtResponse`) and WebSocket connect/disconnect.
  - Post-implementation audit fixes:
    - Fixed **Tender Award & Project Rollback notification deep-links** (`ActivityHierarchyNotificationService.java`, `AuditSnapshotService.java`): `/award` now extracts the created `project.id` and routes to `/projects?openId={projectId}` (instead of the hidden tender), and `/rollback` now extracts `tender.id` and routes to `/new-tenders?editId={tenderId}` (instead of misusing the Project ID as a Tender ID).
    - Fixed **banner session isolation** (`app.component.ts`): cleared `NotificationFocusService` on logout so subsequent users never see a previous user's focused diff banner.
    - Fixed **text selection inside expanded notification diff boxes** (`app.component.html`): stopped click/key propagation on `.notif-diff-box` so copying values doesn't collapse the notification card.
    - Added friendly `RaBill` / `ProjectDeposit` record labels in `AuditSnapshotService` and polished completion-update message grammar.
  - Implemented **Dynamic Field-Level Audit Diffs (CREATE / UPDATE Old→New / DELETE) in Notifications & Redirected Page Banner**:
    - Backend (`AuditPayloadCachingFilter.java`, `AuditSnapshotService.java`, `RealtimeEventInterceptor.java`, `ActivityHierarchyNotificationService.java`, `NotificationService.java`, `UserController.java`): caches mutating JSON `/api/**` request/response payloads (skipping multipart, auth, public, test, backup streams), captures read-only `BEFORE`/`AFTER` snapshots via `EntityManager` across all domain entities and sub-resources (`ProjectLocation`, `ProjectDocument`), redacts sensitive fields (passwords, API keys, secrets, OTPs, tokens), computes exact changed-field diffs (`oldValue` → `newValue`), captures created IDs on `POST` for accurate deep links, and stores structured JSON inside the existing `notifications.metadata_json` column (zero DB migration required). Exposed `metadataJson` & `createdBy` in `NotificationDTO` and real-time WebSocket payloads.
    - Frontend (`notification-route.util.ts`, `notification-focus.service.ts`, `notification-context-banner/*`, `app.component.{ts,html}`, `styles.css`): expanding any notification in the bell drawer renders an inline scrollable field diff table (`CREATE` green values, `UPDATE` red strikethrough old → green new, `DELETE` red deleted values); clicking any notification link or live WebSocket popup redirects to the exact record AND displays the full dismissible `<app-notification-context-banner>` dynamically at the top of the target page across the entire application.
  - Implemented **Dynamic Deep-Link Notification Routing & Clean User-Facing Messages** (`ActivityHierarchyNotificationService.java`, `UserController.java`, `NotificationService.java`, `notification-route.util.ts`, `realtime.service.ts`, `app.component.{ts,html}`, `projects`, `ra-bills`, `user-management`, `role-management`, `master-data`):
    - Backend now extracts the **primary** resource ID (e.g. Project `#33` instead of sub-resource location ID), builds exact deep-link `targetRoute` query strings (`/projects?openId=33&tab=locations|documents|approvals|rabills`, `/new-tenders?editId=...`, `/ra-bills?billId=...`, `/admin/users?editId=...`, `/admin/roles?editId=...`, `/admin/master-data?tab=...`), emits clean human-readable messages (no raw `[/api/...]` paths), includes `entityType`/`entityId` in WebSocket popup payloads, and sets `targetRoute` consistently on user role/hierarchy updates.
    - Added centralized `resolveNotificationTarget(...)` and `formatNotificationMessage(...)` in `Frontend/src/app/utils/notification-route.util.ts`: handles explicit routes, legacy DB rows (deriving deep links from `[/api/...]` or `entityType`/`entityId`), contextual action labels (`Open Project →`, `Open Locations →`, `Open RA Bill →`, `Open Tender →`, `Open User →`, etc.), and hides links automatically when the active user lacks `VIEW` permission for that module.
    - Added `ActivatedRoute.queryParams` deep-link handlers in `ProjectsComponent`, `RaBillsComponent`, `UserManagementComponent`, `RoleManagementComponent`, and `MasterDataComponent` (matching existing `NewTendersComponent`), clearing query params after opening with `replaceUrl: true`.
  - Fixed **Email preview & Full Email Viewer stripping inline CSS** (`sandboxed-email-html.directive.ts`, `email-settings.component.{html,ts,css}`): replaced Angular-sanitized `[attr.srcdoc]` (which stripped `<head>`, `<title>`, and inline `style=""` attributes, revealing hidden preheader text and unstyled tables) with `SandboxedEmailHtmlDirective` (`iframe[appSandboxedEmailHtml]`), which uses `DOMParser` to remove dangerous tags (`script`, `iframe`, `object`, `embed`, `form`, `base`, `meta[http-equiv]`), `on*` handlers, and unsafe URLs while preserving all inline email styles and enforcing `sandbox=""` so previews render identically to Gmail.
  - Fixed **Email & 2FA Audit Log pagination bar & centered overlay modals** (`email-settings.component.{html,css,ts}`): added missing `.modal-overlay`, `.pagination-bar`, `.pagination-label`, `.col-filter`, `.master-table`, and `.empty-state-cell` styles so both the Quick Template Preview and **Full Email Details** dialogs open as centered fixed overlays with pinned header, scrollable body, body scroll lock, and `document:keydown.escape` dismissal instead of rendering inline below the table; neutralized `.card:hover` vertical shift on panels/modals; styled the single-row pagination bar cleanly for light and dark themes.
  - Implemented **Configurable Auto S3 Backup Scheduler & Strict S3-First Manual Backups** (Liquibase `v42_create_db_backup_scheduler_config.sql`):
    - Created singleton table `krs_schema.db_backup_config` (`scheduler_enabled`, `frequency` `DAILY`/`WEEKLY`/`HOURLY`, `schedule_time`, `day_of_week`, `interval_hours`, `timezone`, `last_run_*`, `next_run_at`, `updated_by`/`updated_at`) and excluded it from `.sql` dumps/restores so restores never overwrite active schedule settings.
    - Seeded `DB_BACKUP:EDIT` RBAC action mapping (granted to `SUPER_ADMIN` by default) so enabling/disabling the scheduler and editing schedule times are strictly permission-based.
    - Added `DbBackupConfig`, `DbBackupConfigRepository`, and `DbBackupScheduler` (`@Scheduled` polling every `app.db-backup.scheduler.poll-interval-ms`, default 60s) with overlap protection (`AtomicBoolean`).
    - Extended `DbBackupService` and `DbBackupController` with `GET /config`, `PUT /config`, `POST /run-scheduled-now`, `OP_SCHEDULED_BACKUP` (`scheduled_backup_*.sql`, stores directly in S3 with no browser download, downloadable later from history), and strict S3-first persistence for manual backups (`GET /download` stores in S3 **first**, records `FAILED` history & returns HTTP `500` JSON error if S3 upload fails, then streams the `.sql` file).
    - Upgraded `/admin/db-backup` UI (`DbBackupComponent`, `DbBackupService`, `Constants.DB_BACKUP`, `RestUrl.DB_BACKUP`) with the **Auto S3 Backup Scheduler Configuration** card (enable/disable toggle, frequency, time, day/interval, timezone, next/last run status, `Save Schedule` gated on `DB_BACKUP:EDIT` with `View Only` badge, `Run S3 Backup Now` gated on `EXPORT`/`EDIT`) and added the **`Scheduled`** filter pill & badge in Backup & Upload History (with `⬇ SQL` download per row).
    - Added `app.db-backup.scheduler.*` and scheduler validation/error message keys to `Backend/src/main/resources/application.properties`.
  - Configured **Java 21 Virtual Threads for All Schedulers** (`SchedulerConfig`, `app.scheduler.*`):
    - Added `SchedulerConfig` implementing `SchedulingConfigurer` with a virtual-thread `SimpleAsyncTaskScheduler` (`setVirtualThreads(true)`, prefix `krs-vt-scheduler-`, centralized error handler, graceful shutdown, and configurable fallback to `ThreadPoolTaskScheduler`).
    - All `@Scheduled` jobs (`KeepAliveScheduler` and `DbBackupScheduler`) now execute on virtual threads and log their executing thread for observability.
  - Implemented **Full-Application Real-Time WebSocket Auto-Refresh** (zero new Maven/npm dependencies):
    - Backend (`com.krs.backend.websocket.*` + `WebMvcConfig`): registered programmatic Jakarta WebSocket endpoint `/ws/updates` on Tomcat 11's `ServerContainer` (`WebSocketServerConfig`), enforced JWT + active user + password fingerprint validation on handshake (`RealtimeWebSocketEndpoint`, `RealtimeEventService`), dispatched broadcasts asynchronously on Java 21 virtual threads, added virtual-thread heartbeat pings (`app.websocket.heartbeat-ms`), and auto-broadcasted topic events on every successful `POST`/`PUT`/`PATCH`/`DELETE` `/api/**` request via `RealtimeEventInterceptor` (plus `ALL` on DB restore and scheduled `DB_BACKUP` completion inside `DbBackupService`).
    - Frontend (`RealtimeService`, `Constants.WEBSOCKET`, `RestUrl.WS_URL`, `LoadingService.runSilently(...)`): auto-connects on login with exponential-backoff reconnect & ping/pong, adds live header status pill (`Live` / `Syncing` / `Offline`), silently refreshes notifications & RBAC permissions in `AppComponent`, and subscribes every data-backed page (`Dashboard`, `Projects`, `New Tender`, `RA Bills`, `Deposits`, `Daily Tasks`, `User Management`, `Role Management`, `Master Data`, `System Error Logs`, `Email Settings`, `Database Backup`, `Settings`) to live topic-filtered updates with debouncing and no page refresh or modal disruption.
    - Hardened WebSocket with **per-user active `VIEW` permission filtering**: `RealtimeEventService` checks each active user's `isActive` status (evicting deactivated users immediately on broadcast or heartbeat) and filters every outgoing `DATA_CHANGED` payload against `PermissionService.getCurrentUserPermissions(username)` (`VIEW` pages, cached per unique username per broadcast; `ALL` expands only to permitted topics; `NOTIFICATIONS`/`PERMISSIONS` remain active so live permission grants/revokes immediately update the user's sidebar & redirect off revoked routes in `AppComponent`). Every frontend `onTopicsSilent(...)` call also enforces `requiredViewPage`.
  - **Full Codebase CSS, Icon, Image & Accessibility Audit Pass**:
    - Replaced generic SVG placeholder on Login screen (`login.component.{html,css}`) with the official framed `assets/logo.jpg` brand logo for consistency with header, favicon, and emails.
    - Fixed `AppComponent` `unreadCount$` subscription leak (moved from `refreshUserData` into `ngOnInit`).
    - Added missing `warning` and `info` toast icons & light/dark theme styles (`app.component.html`, `styles.css`), removed hardcoded `0` badge on Approvals sidebar link, added `type="button"` / `aria-label` / keyboard handlers on shell & notification controls, added `keydown.escape` + `role="dialog"` to Deposits modal, added missing `/* NOSONAR */` on gradient text in `styles.css`, and made WebSocket wildcard origin checks case-insensitive (`WebSocketServerConfig.java`).
  - Implemented **DB-Backed General, Branding, Logo & Login Page Settings** (Liquibase `v43_create_app_settings.sql`, RBAC `SETTINGS:VIEW` / `SETTINGS:EDIT`):
    - Replaced hardcoded/unwired General Preferences on `/settings` with singleton `krs_schema.app_settings` (`app_name`, `organization_title`, `default_fiscal_year`, `login_tagline`, `login_footer`, custom S3/local `logo_storage_path` & content type).
    - Added `AppSettings`, `AppSettingsRepository`, `AppSettingsService`, and `AppSettingsController` (public read endpoints for Login screen + RBAC-guarded update/logo upload/reset endpoints storing custom logos in `S3StorageService` under `branding/` with PNG/JPG/WEBP & 2 MB validation).
    - Added `AppSettingsService` on frontend + `APP_SETTINGS` WebSocket topic (delivered to all active logged-in users) so updating the app name, organization title, tagline, footer, or logo reflects **live** across `/settings`, the header bar, favicon, browser tab title, and the **Login screen** without page refresh.
  - Added public `HealthController` (`GET /`, `GET /healthz`) and permitted `/` & `/favicon.ico` in `WebSecurityConfig` so Render's automatic startup health-check probes return `200 OK` instead of triggering `401 AuthenticationException` logs.
  - Replaced `user_notification_reads` with **Per-User `notification_user_mapping` & Targeted WebSocket Notifications** (Liquibase `v44_replace_user_notification_reads_with_mapping.sql`):
    - Extended `notifications` with future-ready optional columns (`title`, `priority`, `target_route`, `entity_type`, `entity_id`, `metadata_json`, `created_by`, `expires_at`).
    - Created `notification_user_mapping` (`id`, `user_id`, `notification_id`, `is_read`, `is_archived`, `created_date`, `read_date`, unique `(user_id, notification_id)`) with 6 performance indexes (`idx_num_user_unread`, `idx_num_user_feed`, `idx_num_notification_id`, `idx_notifications_created_at`, `idx_notifications_entity`, partial `idx_notifications_expires_at`).
    - Safely migrated existing read/unread rows for currently existing users and dropped legacy `user_notification_reads`. Brand-new users now start with zero old notifications, and notifications can be targeted per user or RBAC permission.
    - Added `NotificationService` (`notifyUsers`, `notifyAllActiveUsers`, `notifyUsersWithPagePermission`, `archiveForUser`), `RealtimeEventService.sendTopicsToUsers(...)` for targeted WebSocket pushes, removed `/api/notifications` from global `RealtimeEventInterceptor`, wired live scheduled-backup notifications for `DB_BACKUP:VIEW` users, and upgraded frontend `NotificationService` & `AppComponent` (fixing slice-based `unreadCount$` overwrite, adding dismiss/archive and click-to-navigate `targetRoute`).
  - Added **User Reporting Hierarchy (`reported_to_user_id`)** (Liquibase `v45_add_user_reporting_hierarchy.sql`):
    - Added nullable FK column `users.reported_to_user_id` (NO default value) with index `idx_users_reported_to_user_id`.
    - One-time migration assigned existing non-`SUPER_ADMIN` users to `DUSHYANT` (`SUPER_ADMIN` users remain `NULL`/Top Level).
    - Enforced mandatory reporting user validation for non-`SUPER_ADMIN` roles (optional for `SUPER_ADMIN`), self-report block, and circular-loop detection in `UserController` (`POST /api/users`, `PUT /api/users/{id}`, plus `GET /api/users/managers` and `reportedToUserId` filter on `GET /api/users`).
    - Added **Reports To** column, **All Managers** filter, and dynamic mandatory/optional **Reports To** dropdowns in both **Add New User** & **Change Profile** modals on `/admin/users`.
    - Enforced **`SUPER_ADMIN`-only role & reporting-manager changes** (HTTP `403` on backend + disabled/locked UI controls for non-`SUPER_ADMIN` admins), automatic **targeted notifications** to affected user + new manager + previous manager on any role/reporting change, and automatic async (virtual-thread) **hierarchy activity notifications** via `ActivityHierarchyNotificationService` hooked into `RealtimeEventInterceptor` so reporting managers receive live WebSocket bell alerts whenever subordinate users add, update, delete, award, rollback, or restore data across any module.
  - Added **Right-Side Auto-Dismiss Live WebSocket Notification Popups**:
    - Extended `RealtimeEvent` & `RealtimeEventService.sendTopicsToUsers(...)` with an optional `payload` preview emitted only on newly created notifications (`NotificationService.notifyUsers(...)`).
    - Added message-style stacked popups on the bottom-right (`AppComponent`, `RealtimeService.notificationPopups$`, `Constants.NOTIFICATION_POPUP`: `6s` auto-dismiss, max `4` visible, hover-to-pause progress bar, click to mark read & open `targetRoute`, `✕` dismiss, dark/light theme support).
    - Added Web Audio API **`NotificationSoundService`** playing pleasant two-tone (or urgent three-tone for `HIGH`/`URGENT`) chimes on incoming WebSocket notification popups with a per-user **🔊 / 🔇 mute toggle** in the top header bar (persisted in `localStorage`, zero external audio assets).
  - Added **Dynamic Notification Sound Selector (Liquibase `v46_add_notification_sound_setting.sql`) & Comprehensive Security Hardening**:
    - Added `app_settings.notification_sound` with 6 synthesized Web Audio presets (`CLASSIC_CHIME`, `SOFT_PING`, `BELL_RING`, `DIGITAL_POP`, `WARM_MARIMBA`, `GENTLE_DROP`), auto-preview on card click on `/settings` (no separate Test button), `SETTINGS:EDIT` enforcement, and instant live propagation via `APP_SETTINGS` WebSocket topic.
    - Added `AuthRateLimitFilter` (per-IP 60s sliding-window rate limits on `/api/auth/login`, `/verify-otp`, `/resend-otp`, and `/api/public/**` returning HTTP `429` + `Retry-After`).
    - Locked down `GET /api/test/s3` (`@PreAuthorize("@rbac.can('DB_BACKUP', 'VIEW')")`, removed from `permitAll()`).
    - Added strict HTTP security headers in `WebSecurityConfig` (`X-Content-Type-Options`, `X-Frame-Options: DENY`, `Referrer-Policy`, `HSTS`, `CSP`, `Permissions-Policy`) and safe JSON error responses on `401`/`403`/`500` (`GlobalExceptionHandler` no longer leaks raw exception details to clients).
    - Added strict `sortBy` allowlists in `UserController` & `RoleController`, reserved-name check in `RoleController.createRole(...)`, and image magic-byte signature verification for logo uploads in `AppSettingsService`.
  - Fixed **theme reset / unnecessary logout when updating only `Reports To`** on the logged-in user's profile: `UserManagementComponent.saveUser()` now forces re-login only when `username` or `roles` actually changed (updating `reportedToUserId`, `email`, or `2FA` preserves the active session and theme), and `LoginComponent` applies the user's DB theme before `saveToken(...)` fires `authState$`.
  - Upgraded **Email Dispatch Audit Log** (`/admin/email-settings`, Liquibase `v47_add_email_log_body_html.sql`): added `email_logs.body_html` storing rendered HTML on every dispatched email, default `10` rows/page pagination with `Rows per page` (`10`/`25`/`50`/`100`) & page counter, and a **Full Mail (`👁 View Mail`)** column opening a sandboxed Desktop/Mobile email viewer modal with complete metadata.
  - Fixed **Notification Redirect & Full-UI Browser Timezone Display**:
    - Clicking a notification inside the bell drawer now only expands/collapses and marks it as read (no unintended redirect to `/dashboard`); added an explicit **`Open →`** link for module routes and cleared `/dashboard` target on user role/manager change alerts.
    - Exposed `serverTimeZone` and `serverUtcOffset` on `GET /api/public/app-settings` (`AppSettingsService`), added `parseServerTimestamp(...)` (`date-time.util.ts`) and standalone `LocalDateTimePipe` (`| localDateTime`), and converted all server-generated timestamps across Notifications (`timeAgo` + exact time), Email Logs, System Error Logs, Database Backup History, Settings `updatedAt`, and Project documents/upload history to the logged-in user's exact browser timezone (fixing the 5h 30m UTC offset mismatch in IST).
  - Fixed **Spring Boot 4 `VIA_DTO` Pagination Across All Affected Pages & Redesigned System Error Logs Table**:
    - Updated `PageResponse<T>` (`system-error-log.service.ts`, `master-data.service.ts`), `SystemErrorLogsComponent`, and all 3 tabs of `MasterDataComponent` (`Department`, `Ref Person`, `Related To`) to read `res.page?.totalElements` / `res.page?.totalPages` (fixing `Showing 0 of 0` & disabled `Next`/`Previous` buttons).
    - Fixed `UserManagementComponent` `Showing 1 - 0 of 0` edge case when `totalUsers === 0`.
    - Redesigned `/admin/error-logs` (`system-error-logs.component.{html,css}`) with cohesive light/dark theme toolbar, count chip, monospace endpoint pills, high-contrast HTTP status/method badges, unified pagination bar, explicit `type="button"` attributes, and keyboard-accessible Stack Trace modal.

- **2026-12-26:**
  - Implemented **Database-Backed & Backend-Enforced Role/User RBAC Permissions**:
    - Added Liquibase `v36_seed_rbac_pages_actions_permissions.sql` seeding 6 actions, 13 pages, page-action mappings, and default grants for `SUPER_ADMIN`, `ADMIN`, and `USER`.
    - Upgraded `PermissionDTO`, `PageActionMappingRepository`, `RolePageActionMappingRepository`, `UserPageActionMappingRepository`, and `PermissionService` (effective resolution with `SUPER_ADMIN` protection, role matrix read/save, 3-state user override read/save).
    - Added `RbacGuard` (`@Component("rbac")`) and expanded `PermissionController` (`/me`, `/role/{roleId}/matrix`, `PUT /role/{roleId}`, `/user/{userId}/matrix`, `PUT /user/{userId}`).
    - Applied `@PreAuthorize("@rbac.can(...)")` across all backend controllers (`ProjectController`, `ProjectDocumentController`, `RaBillController`, `DashboardController`, `TodoGoalController`, `UserController`, `RoleController`, `DepartmentMasterController`, `RefPersonMasterController`, `RelatedToMasterController`, `SystemErrorLogController`, `EmailAdminController`, `TenderController`) while preserving safe cross-module dropdown reads.
    - Added `permissionGuard`, `Constants.PAGE_KEYS` / `ACTION_KEYS` / `RBAC`, `RestUrl` permission endpoints, updated `PermissionService` (with `shareReplay(1)` in-flight deduplication), dynamic sidebar filtering, post-login permission loading, and built editable **Role Permission Matrix modal** (`/admin/roles`) and **3-State User Permission Override modal** (`/admin/users`).
    - Hardened RBAC pass: protected `SUPER_ADMIN` role from rename/deactivation in `RoleController.updateRole(...)`, updated `LoginComponent.ngOnInit()` to redirect to the user's first permitted route, and aligned action-button visibility (`Projects`, `RA Bills`, `System Error Logs`, `Settings`, `Role Management`, `User Management`).
    - Added **Role-wise Permissions Summary column & inline Compare/Edit Permission Matrix tab** directly on `/admin/roles` backed by `GET /api/permissions/roles/summary`, `GET /api/permissions/roles/matrix`, and `PUT /api/permissions/roles/matrix` so `SUPER_ADMIN` can inspect and edit all roles' permissions side-by-side in one view.
    - Redesigned `/admin/roles` UX (`role-management.component.{ts,html,css}`, `Constants.RBAC.MODULE_SECTIONS` & `PAGE_ICONS`): added KPI summary strip, progress bars + ordered module chips + status pills + direct `Manage` button on **Roles Overview**, and **Permission Matrix** with collapsible sidebar-grouped sections (1 row per module with clickable action toggle pills + per-module `All` toggles + `Grant all`/`Clear all` per role), **Single Role Grid** switcher, emerald locked `SUPER_ADMIN` pills, dirty-change highlights, and sticky bottom save bar.
    - Fixed auto-scroll-to-top jump when toggling lower Permission Matrix fields by caching `filteredCompareSections` (instead of recreating objects on every change detection cycle), adding `trackBy` functions across matrix `*ngFor` loops, and changing `.rm-sticky-save-bar` to `position: fixed` with bottom clearance on `.rm-matrix-card`.
    - Enabled **login with either Username or Email** (case-insensitive) in `UserDetailsServiceImpl` (also honoring `isActive`), updated `AuthController` to return clean HTTP `401` messages (`app.messages.auth.bad-credentials` / `account-disabled`) instead of HTTP `500`, prevented `KrsService` from showing "Session expired" on login `401`, and updated Login UI labels/placeholders to **Username or Email**.
    - Fixed 2FA **6-digit OTP box CSS specificity & paste/type handling** in `login.component.{css,html,ts}` so `.form-group input` no longer overrides `padding: 0` or `border` (all 6 boxes now render crisply inside the card with full type, paste, overwrite, and autofill support).
    - Enforced **VIEW-only read-only UI** across all remaining pages (`settings`, `daily-tasks`, `master-data`, `approvals`, `eot`): disabled inputs/selects/checkboxes, added `👁 View Only` badges on Settings & Approvals, and hid unauthorized Create/Edit/Delete buttons.
    - Completed full **15-template RBAC UI audit**: gated Project Detail tabs/buttons (Sub-site add/edit/delete, hidden RA Bills tab without `RA_BILLS:VIEW`, RA bill submit/upload/edit/delete, Document upload/delete), `RaBillChecklistModalComponent` (`Edit Bill`, file upload/replace/remove), `EmailSettingsComponent` (`CREATE`/`EDIT`/`DELETE` + disabled config inputs), `DashboardComponent` (`All Tasks` link + fixed `RouterLink` import), and hid empty `Actions` column on `MasterDataComponent`.
  - Implemented **26-12-2026 Feature Release (all 7 requirements)**:
    - **Req 1 (Approvals/Manjuri Additional Amounts → Executive Dashboard):** Added `ApprovalController` CRUD (`/api/projects/{projectId}/approvals`, `/api/approvals/{id}`), inline Add/Edit/Delete form in Project Detail Approvals tab, and live **Tender Amount**, **Additional Amount**, and **Total EST Amount** (`Tender + Additional`) on Executive Dashboard Overview.
    - **Req 2 (Withheld Status & Release Date after Final Bill):** Added `withheldStatus` (`Not Released` / `Released`) & `withheldReleaseDate` (required when `Released`) on `Project`, `RaBill`, `RaBillChecklistModalComponent`, and Project Step 5 / Overview.
    - **Req 3 & 4 (DD in Favour of + EMD Status & Dates):** Added `tfDdInFavourOf` & `emdDdInFavourOf` on both TF and EMD rows, plus `emdStatus` (`Pending` / `Released` / `NA`), `emdValidityDate`, and `emdReleaseDate` (disabled when `NA`, release date required when `Released`) in both Projects Step 2 and New Tender.
    - **Req 5 (New Tender tab `/new-tenders`):** Added `v37` `new_tenders`, `NewTender`, `NewTenderService`, `NewTenderController`, and `NewTendersComponent` with KPI strip (**Total Filled**, **Awarded**, **Not Awarded**, **Result Pending**, **Award %**), `Our Position` (`L-2`, `L-3`, ...), and one-click **Award & Move to Projects** (preserves count in Award %).
    - **Req 6 (Deposits tab `/deposits`):** Added `v37` `project_deposits`, `ProjectDeposit`, `DepositService`, `DepositController`, and `DepositsComponent` tracking `EMD`, `RM`, `SD`, `ADDITIONAL_SD`, and `WITHHELD` with `Received` / `Pending` / `Not Received`, release date validation, filters, totals, and bidirectional sync with `Project` & `RaBill`.
    - **Req 7 (Liability Period Count & SD/RM Release Alerts):** Added `liabilityPeriodYears` (manual per project), shared `liability.util.ts` & backend `DepositService` exact date math (`Liability End Date = Completion Date + Years`), live `"X years Y months Z days left"` / `"Liability Period Completed"` / `"Liability period not set"`, and separate SD/RM alerts (60d/30d upcoming, Due, >30d Overdue) on **Dashboard**, **Project Overview**, and **Deposits** (stopping once `Received` with release date).
    - Rescan & hardening pass on `v37` features: preserved manual `Not Received` status for `EMD`/`WITHHELD` across `DepositService.syncFromProject(...)`, avoided creating spurious pending rows for zero-amount `NA` EMDs, blocked duplicate `tenderId` promotion and accidental un-awarding in `NewTenderService`, and added safe default initialization (`emdStatus = 'Pending'`, `withheldStatus = 'Not Released'`) in `ProjectsComponent` and `RaBillChecklistModalComponent`.
    - Split RA Bill Pre-Audit Checklist **Cost of W.O.** into three separate rows (modal + Print PDF, labels in `Constants.RA_BILL_CHECKLIST.LABELS`): **5. Cost of W.O.** (base tender cost), **6. Additional Cost of W.O.** (`approvals` sum), and **7. Total Cost of W.O.** (highlighted sum), renumbering subsequent rows (`8`–`11`); kept backend `RaBillService.resolveProjectContractCost(...)` and `ApprovalController` `pendingWorkAmount` sync aligned.
    - Resolved **file upload / download failures** & wired **external S3-compatible object storage** (Neon / Cloudflare R2 / Backblaze B2 / AWS S3) for both RA Bills and Project Documents:
      - Added `spring.servlet.multipart.max-file-size=25MB` & `max-request-size=30MB` (fixing Spring Boot's default `1MB` limit) and `MaxUploadSizeExceededException` HTTP `413` handler in `GlobalExceptionHandler`.
      - Extended `S3StorageService` with `s3://` reference helpers, key-length clamping (`VARCHAR(255)`-safe), `uploadObject`, streaming `openObjectStream`, and `deleteObject`.
      - Updated `RaBillService` and `ProjectDocumentService` to store/stream/delete via `S3StorageService` when `aws.s3.enabled=true` (falling back to local disk only when disabled, while staying backward-compatible with legacy local paths), and documented `AWS_S3_*` env vars in `Backend/render.yaml`.
      - Updated default `aws.s3.bucket` to `krs-assets` in `application.properties` / `S3StorageService` and returned `s3StorageService.getBucketName()` in `TestController.testS3()`.
      - Switched frontend file view/download (`RaBillService.downloadBillCopy`, `ProjectService.downloadProjectDocument`, `RaBillsComponent`, `RaBillChecklistModalComponent`, `ProjectsComponent`) from unauthenticated `window.open(...)` (HTTP `401`) to JWT-authenticated `HttpClient` blob downloads, added `Constants.FILE_UPLOAD` (`25 MB` client check), reset file `<input>` values for retry, and eliminated duplicate error toasts.
    - Replaced all 11 native browser `confirm(...)` popups and remaining `alert()` calls with a global theme-aware **`ConfirmDialogService` modal** rendered in `AppComponent` (`styles.css`, `Constants.CONFIRM_DIALOG`, `z-index: 12000`, `Escape` key & backdrop close, `danger`/`primary` variants) and `ToastService.info(...)`.
    - Fixed dark-mode button/badge contrast in `styles.css` (`[data-theme="dark"] .btn-secondary:hover`, `.badge-*`) and added dedicated light/dark-mode `.rab-copy-btn` styles for RA Bills **Copy** column (`View` / `View Copy` / `Upload`), also gating the flat-table `Upload` label on `RA_BILLS:UPLOAD`.
  - Implemented **27-12-2026 Feature Release — List 2 (all 7 requirements, Liquibase `v38_list2_requirements.sql`)**:
    - **Req 1 (New Tender: Not Awarded – EMD Pending filter):** Added `notAwardedEmdPendingCount` & `notAwardedEmdPendingAmount` summary metrics, KPI card, and `Not Awarded – EMD Pending` filter pill (`NewTenderService`, `NewTendersComponent`). Changing EMD Status to `Released`/`NA` removes tenders from the filter automatically.
    - **Req 2 (Dashboard Sub-site Time Limit Alerts):** Added `GET /api/projects/sub-site-time-limits` (`ProjectController`), evaluating every non-completed sub-site individually (honoring approved extensions), sorted nearest date first, marking `"Time Limit Expired"` with days over, and displaying Project Name, Tender ID, Sub-site Name, Due Date, and Days Left on **Dashboard**.
    - **Req 3 (Two-Part RM Release — First RM & Last RM):** Added editable per-project `rmFirst*` & `rmLast*` columns (`rm_first_percent`, condition, due date, amount, status, release date; `rm_last_*` with `After Liability Period` / `Against FDR`), **Total RM / RM Released / RM Balance** summary + auto-split helper, independent alerts, and separate `RM_FIRST` / `RM_LAST` rows in **Deposits** (`DepositService`, `DepositsComponent`, `ProjectsComponent`).
    - **Req 4 (SD Released Checkbox + Release Date):** Added `sd_released` & `sd_release_date` (mandatory when checked, bidirectionally synced with `Deposits` `SD` row as `Received`) in `Project`, `ProjectController`, `DepositService`, and `ProjectsComponent`.
    - **Req 5 (Overall Status Auto-Update & Site Count):** Added `ProjectController.recalculateProjectStatus(...)`, `v38` SQL backfill for old completed projects, `@Formula` `totalSitesCount`/`completedSitesCount`, and `"X of Y sites completed"` display across **Projects** list/detail and **Dashboard** (also fixing Dashboard's case-sensitive `'COMPLETED'` badge check).
    - **Req 6 (Award Confirmation & Zero-Data-Loss Rollback to New Tender):** Updated Award confirmation dialog to `"Move this tender to Projects?"` (`Yes` / `Cancel`), added `GET /api/new-tenders/project/{projectId}/rollback-preview` & `POST /api/new-tenders/project/{projectId}/rollback` (`NewTenderService`, `NewTenderController`), and added **`↩ Move back to New Tender`** button on Project Detail. Rolled-back projects are soft-archived (`archived_to_new_tender = TRUE`, excluded from Projects/Dashboard/Deposits/RA Bills/Alerts) with all bills/approvals/SD/RM/sites/docs preserved in `new_tenders.saved_project_id` and automatically restored on re-award.
    - **Req 7 (Deposits Tab: Hide Amount ≤ ₹0):** Filtered out rows with `amount <= 0` in `DepositService.getAllDeposits(...)` and `getActiveLiabilityAlerts()` so zero/blank entries are hidden from tables, totals, counts, and alerts without deleting project data (reappearing automatically when an amount > ₹0 is entered).
  - Implemented **Full Database Backup & Restore (`.sql`) Module** (Liquibase `v39_create_db_backup_history.sql`, RBAC-protected **`DB_BACKUP`** page at `/admin/db-backup`):
    - Pure-Java PostgreSQL JDBC export/restore (`DbBackupService`, `DbBackupController`, `DbBackupHistory`, `DbBackupHistoryRepository`) requiring no `pg_dump`/`psql` binaries — works identically on Render Free Docker, Neon PostgreSQL, and Local PostgreSQL.
    - Full `.sql` export generates `CREATE TABLE IF NOT EXISTS` DDL, FK-safe `TRUNCATE TABLE ... RESTART IDENTITY CASCADE`, topological parent-before-child `INSERT INTO` queries, and serial sequence `setval(...)` resets (preserving Liquibase metadata & `db_backup_history`).
    - Atomic transactional `.sql` restore with quote/comment/dollar-quote-aware statement splitter, optional automatic pre-restore safety backup (`AUTO_BACKUP`), complete rollback on any SQL failure, snapshot persistence via `S3StorageService` (`db-backups/`), and full audit history.
    - Seeded `DB_BACKUP` RBAC page (`VIEW`, `EXPORT`, `UPLOAD`, `DELETE`, granted to `SUPER_ADMIN` by default and manageable via Role/User Management) and built theme-aware Angular UI (`DbBackupComponent`, `DbBackupService`, `Constants.DB_BACKUP`, `RestUrl.DB_BACKUP`).
    - Code audit & hardening pass across `v38`/`v39`: fixed `E'...'` escape-string boundary detection in `DbBackupService.splitSqlStatements(...)`, added `CHAR(N)` DDL formatting, sorted composite primary keys by `KEY_SEQ`, and separated `safety_backup_` snapshot filenames from manual downloads.
    - Upgraded `DbBackupService.generateFullBackup(...)` to emit **table-wise self-contained SQL blocks**: `CREATE SCHEMA IF NOT EXISTS` → Phase 1 `DROP TABLE IF EXISTS ... CASCADE` (children before parents) → for each table (parent-before-child): `CREATE TABLE IF NOT EXISTS` → `UNIQUE`/`CHECK`/`FOREIGN KEY` constraints & `CREATE INDEX IF NOT EXISTS` (via `pg_constraint`/`pg_index`, deferring any cyclic FKs) → `INSERT INTO` rows → `setval(...)` sequence reset. Updated the **Database Backup** UI description card accordingly.
  - Implemented **27-12-2026 Feature Release — List 4 (all 3 requirements, Liquibase `v41_location_completion_fields.sql`)**:
    - **Req 1 (Sub-Location Completed Checkbox & Time Limit Alert Stop):** Added `is_completed` & `actual_completion_date` on `project_locations` (`ProjectLocation`), updated `Project.completedSitesCount` `@Formula`, added `PATCH /api/projects/{id}/locations/{locationId}/completion` (`ProjectController`), and wired inline checkbox + completion date + modal controls in **Projects**. Ticking a sub-location removes only that sub-location's Dashboard time limit alert; completing the whole project removes all its time limit alerts; unticking restores the alert; **SD / RM liability alerts remain active**.
    - **Req 2 (Dashboard Tender Submission Section & Last Day Today Banner):** Extended `GET /api/new-tenders/submission-reminders?includeAll=true` to return all `Not Submitted` tenders sorted nearest-date-first with `OVERDUE` (`Submission Date Over`), `LAST_DAY_TODAY` (`Last Day Today`), `DUE_7D`, and `UPCOMING` levels. Added red top-of-Dashboard **`LAST DAY TODAY`** banner, dedicated **Tender Submission Status** table with `All / Not Submitted / Due in 7 Days / Last Day Today / Submission Date Over` filters, and click-to-open (`/new-tenders?editId=<id>`) deep link in `NewTendersComponent`.
    - **Req 3 (Hide Moved Tenders from New Tender Tab — No Double EMD):** Filtered `awardedProjectId != null` tenders out of `NewTenderService.getAllWithSummary()` `data`, `notAwardedEmdPending*` totals, `getSubmissionReminders()`, and `getFilteredTenders()` (Excel export), while keeping them counted in `Total Tenders Filled`, `Awarded`, and `Award %`. Their EMD is now counted only once in **Deposits** via their Project; rolling back restores the tender and its EMD to **New Tender**.
  - Implemented **27-12-2026 Feature Release — List 3 (all 3 requirements, Liquibase `v40_new_tender_submission_status.sql`)**:
    - **Req 1 (New Tender: Excel Import/Export & Combined EMD Filter):** Added `NewTenderExcelService` + `NewTenderController` endpoints (`GET /api/new-tenders/export`, `GET /api/new-tenders/template`, `POST /api/new-tenders/import/preview`, `POST /api/new-tenders/import/confirm`), seeded `EXPORT`/`UPLOAD` RBAC actions for `NEW_TENDERS`, added preview modal highlighting `VALID` / `DUPLICATE` / `ERROR` rows before saving, and added combined `EMD Filter` (`All`/`Pending`/`Released`/`NA`) working with the Tender Result filter plus live count & total EMD strip.
    - **Req 2 (New Tender: Submission Status & Deadline Reminders):** Added `submission_status`, `last_submission_datetime`, and `submitted_on` (with `v40` backfill for existing submitted/awarded tenders). Default is `Not Submitted`; `Submitted On` is required when `Submitted`; `Tender Result` and `Award` are locked until `Submitted`; `Total Tenders Filled` and `Award %` count only `Submitted` tenders. Added `GET /api/new-tenders/submission-reminders` (7d / 3d / 1d / overdue `"Submission Date Over"`, nearest first, stops once `Submitted`) displayed on both **New Tender** and **Executive Dashboard**.
    - **Req 3 (Deposits: Date Sorting, Live Search, Synced Totals & Clear):** Added live search (project name, tender ID, deposit type/label, or amount), sorting by **Date of Release** & **Liability End Date** (oldest/newest first, rows without dates always last), dynamic KPI totals matching filtered rows, and a **Clear** button (`DepositsComponent`, `Constants.TENDERS_DEPOSITS.DEPOSIT_SORT_OPTIONS`).
  - Redesigned the **2FA OTP Verification** screen (`login.component.{ts,html,css}`) with a shield-check badge, masked email pill, 6 individual auto-advancing OTP digit boxes (with Backspace/Arrow/Paste support), expiry hint, and balanced Resend/Back controls.
  - Polished `LOGIN_OTP` & `TEST_EMAIL` email templates (`v35_polish_email_templates.sql`) and upgraded `/admin/email-settings` UI with template cards, cursor-aware placeholder chips, sandboxed Desktop/Mobile live iframe preview, quick preview modal, delivery checklist, and log filters.
  - Updated default Brevo sender email to `sbkrs007@gmail.com` (`application.properties`, `EmailService.java`, `v33`, and idempotent `v34_update_default_sender_email.sql`).
  - Implemented **Brevo Email 2FA (OTP) & Table-Based Email Management**:
    - Added Liquibase `v33_create_email_2fa_and_templates.sql` (`users.two_factor_enabled`, `email_config`, `email_templates` seeded with logo-branded `LOGIN_OTP` and `TEST_EMAIL`, `email_otp_tokens`, `email_logs`).
    - Added backend `EmailService` (Brevo API dispatch, table-driven template rendering, `300`/day quota enforcement, audit logging), `OtpAuthService` (BCrypt-hashed 6-digit OTP, expiry, max attempts, resend cooldown), `EmailAdminController` (`@PreAuthorize("hasRole('SUPER_ADMIN')")`), and updated `AuthController` (`/verify-otp`, `/resend-otp`) and `UserController` (`twoFactorEnabled`).
    - Added frontend **2-step OTP Login UI**, **User Management 2FA badges/toggles**, `EmailAdminService`, and **SUPER_ADMIN-only `/admin/email-settings`** page (daily quota KPIs, config + test email, template editor with live preview, audit logs).
  - Added global API loading overlay powered by `LoadingService`, `LoadingInterceptor` (`app.config.ts`), `Constants.LOADING`, and `styles.css` so every API call across the application shows the centered spinner (excluding silent polling/availability checks).
  - Updated **Dashboard** Time Limit Status and Alerts cards to display **Tender ID** alongside **Package No.** via `DashboardComponent.getProjectDisplayLabel(...)`.
  - Enforced **sub-site Start Date ≥ project Work Order Date** on both frontend (`projects.component.{ts,html}`, `constant.ts`, datepicker `min`, inline error, blocked submit) and backend (`ProjectController.java`, `application.properties`).
  - Moved the **Sub-Location-wise Time Limits** card from Step 3 to **Step 4: Location Sub-Sites** (right above the Details of Location table) in `projects.component.html`, removing the redundant Step 4 jump button and updating helper texts.
  - Added non-blocking inline warning below **Withheld Release** on Final Bills when the entered amount does not match the available withheld balance (`ra-bill-checklist-modal`, `constant.ts`).
  - Removed **DIST. ACCOUNT OFFICER** and **AUDIT OFFICER** signature row from the RA Bill Checklist modal and print view.
  - Enforced minimum **Step 1: Tender Header** save requirements (**Department Name** and **Tender ID**) on both frontend (`projects.component.{ts,html,css}`, `constant.ts`) and backend (`ProjectController.java`, `application.properties`).
  - Audit & hardening pass:
    - Fixed RA Bill `grossBillAmount` pre-fill so 2nd+ RA bills subtract `amountPaidUptoPreviousBills` instead of duplicating `workCompletedAmount`, ran `ensureDefaultRateValues()` before `recalculateFromGross()`, and recalculated when default rates load.
    - Enforced `withheldAmount = 0` on Final Bill both in `RaBillService.applyChecklistFields(...)` and when initializing an existing Final Bill in `RaBillChecklistModalComponent`.
    - Added backend validation for mandatory sub-site **Block / Taluka**, **School ID**, and **School Name** in `ProjectController.addLocation` / `updateLocation` using `application.properties` messages (`app.messages.validation.location-*`).
  - Removed **SD RAB Deduction**, **SD RAB Return Amount**, and **Additional Deduction** inputs from Project Step 3 Security Deposit Details.
  - Simplified **Add/Edit Location Sub-Site** modal (removed Asset Quantities & Work Scope; made **Block**, **School ID**, and **School Name** mandatory) and cleaned up unnecessary table columns in Step 4 and Project Detail Locations tab.
  - Updated **RA Bill Checklist modal**: pre-fills **Gross Bill Amount** from `project.workCompletedAmount` on create, hides/zeros **Withheld** on Final Bill (retaining **Withheld Release**), and renamed **Pre Audit remarks** to **Remarks** (modal + print view).
  - Updated **Dashboard** to display **Package No.** (with fallbacks) instead of project name in Time Limit cards, table, and alerts.
  - Removed **Payments** tab (`/payments`) from sidebar, routes, and deleted `components/payments`.
  - Extended Indian number formatting (`appIndianNumber` + `en-IN` grouping) to all remaining amount inputs/displays: Projects cost range filters, all 12 RA Bill Checklist modal monetary inputs, Approvals excess amount input, and Dashboard fallback amount.
  - Enabled global **Indian number formatting (`en-IN`)** in `app.config.ts` and added reusable `IndianNumberDirective` (`appIndianNumber`) for monetary inputs in `ProjectsComponent`.
  - Reversed **Above / Below rate colors** so **Above Estimate** is **Green** and **Below Estimate** is **Yellow/Amber** consistently across Step 2 pills/banners and the Projects table variance badge.
  - Updated `Backend/Dockerfile` to use Google's GCS Maven Central mirror (avoiding HTTP `429 Too Many Requests` on Render) and added a separate `pom.xml` dependency-caching layer before copying `Backend/src`.
  - Fixed Jackson `3.1.5` deserialization failure on RA Bill save and Project Tender save (`Project.java`, `RaBill.java`, `Approval.java`, payload cleanup in `projects.component.ts` & `ra-bill-checklist-modal.component.ts`).
  - Added `@Transactional` and lazy association initialization on `ProjectController.createProject` and `updateProject` to prevent `LazyInitializationException` under `open-in-view=false`.
  - Removed **Site Visits** (`/visits`), **Hindrance** (`/hindrance`), and **Material & Quality** (`/materials`) from sidebar, routes, and stub component folders.
  - Created `SYSTEM_ARCHITECTURE.md` and updated `GEMINI.md` agent rules.
- **2026-12-25:**
  - Allowed saving projects when **Tendered Cost (After Negotiation)** exceeds **Estimated Tender Cost (EST. COST)**.
  - Updated `Rate / Above Below % (+/-)` bidirectional calculation and replaced blocking error banner with non-blocking Above/Below/At Par indicators.
