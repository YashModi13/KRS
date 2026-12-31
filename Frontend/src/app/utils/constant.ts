// Toggle flag: true for local backend (http://localhost:8081/api), false for Render production backend (https://krs-backend-uv4l.onrender.com/api)
export const IS_LOCAL_ENVIRONMENT = false;

export const BACKEND_URLS = {
  LOCAL: 'http://localhost:8081/api',
  PRODUCTION: 'https://krs-backend-uv4l.onrender.com/api'
};

export const API_BASE_URL = IS_LOCAL_ENVIRONMENT ? BACKEND_URLS.LOCAL : BACKEND_URLS.PRODUCTION;

const KRS_ICONS = {
  DASHBOARD: 'assets/icons/Dashboard.png',
  NEW_TENDERS: 'assets/icons/New Tender.png',
  PROJECTS: 'assets/icons/Projects.png',
  ACTIVE_PROJECTS: 'assets/icons/Active Projects.png',
  AWARDED: 'assets/icons/Awarded.png',
  CONTRACT_VALUE: 'assets/icons/Contract Value.png',
  RA_BILLS: 'assets/icons/RA Bills.png',
  DEPOSITS: 'assets/icons/Deposits.png',
  RETENTION_MONEY: 'assets/icons/Retention Money Held.png',
  SECURITY_DEPOSITS: 'assets/icons/Security Deposits.png',
  USER_MANAGEMENT: 'assets/icons/User Management.png',
  ROLE_MANAGEMENT: 'assets/icons/Role Management.png',
  MASTER_DATA: 'assets/icons/Master Data.png',
  ERROR_LOGS: 'assets/icons/System Error Logs.png',
  EMAIL_SETTINGS: 'assets/icons/Email & 2FA.png',
  DB_BACKUP: 'assets/icons/Data Backup.png',
  SETTINGS: 'assets/icons/Settings.png',
  EDIT: 'assets/icons/Edit.png',
  DELETE: 'assets/icons/Delete.png',
  SAVE: 'assets/icons/Save.png'
};

export const Constants = {

  PAGINATION: {
    DEFAULT_LIMIT: 10,
    DEFAULT_OFFSET: 0,
    OPTIONS: [10, 25, 50, 100]
  },
  THEME: {
    LIGHT: 'light',
    DARK: 'dark',
    DEFAULT: 'light'
  },
  APP: {
    TITLE: "KRS Construction Project Management",
    NAME: "KRS Construction",
    SUBTITLE: "Gujarat PWD",
    VERSION: "1.0.0",
    DEFAULT_LANGUAGE: "en",
    LOCALE: "en-IN"
  },
  ICONS: KRS_ICONS,
  LOADING: {
    DEFAULT_MESSAGE: "Loading, please wait...",
    SHOW_DELAY_MS: 120,
    EXCLUDED_URL_PATTERNS: [
      '/notifications/unread-count',
      '/notifications/module-rules/meta',
      '/users/my-team',
      '/users/theme',
      '/ai/status',
      '/ai/chat',
      '/ai/sessions',
      '/public/app-settings',
      '/projects/check-tender-id',
      '/users/check-username',
      '/users/check-email',
      '/roles/check-name'
    ]
  },
  WEBSOCKET: {
    PATH: '/ws/updates',
    RECONNECT_BASE_MS: 2000,
    RECONNECT_MAX_MS: 30000,
    PING_INTERVAL_MS: 25000,
    DEBOUNCE_MS: 250,
    TOPICS: {
      ALL: 'ALL',
      DASHBOARD: 'DASHBOARD',
      PROJECTS: 'PROJECTS',
      NEW_TENDERS: 'NEW_TENDERS',
      RA_BILLS: 'RA_BILLS',
      DEPOSITS: 'DEPOSITS',
      APPROVALS: 'APPROVALS',
      DAILY_TASKS: 'DAILY_TASKS',
      USERS: 'USERS',
      ROLES: 'ROLES',
      PERMISSIONS: 'PERMISSIONS',
      MASTER_DATA: 'MASTER_DATA',
      ERROR_LOGS: 'ERROR_LOGS',
      EMAIL_SETTINGS: 'EMAIL_SETTINGS',
      DB_BACKUP: 'DB_BACKUP',
      NOTIFICATIONS: 'NOTIFICATIONS',
      SETTINGS: 'SETTINGS',
      APP_SETTINGS: 'APP_SETTINGS',
      PRESENCE: 'PRESENCE'
    }
  },
  NOTIFICATION_POPUP: {
    DURATION_MS: 6000,
    MAX_VISIBLE: 4,
    SOUND_ENABLED_DEFAULT: true,
    SOUND_STORAGE_KEY_PREFIX: 'krs_notif_sound_',
    DEFAULT_SOUND_PRESET: 'CLASSIC_CHIME',
    SOUND_PRESETS: [
      { value: 'CLASSIC_CHIME', icon: '🔔', label: 'Classic Chime', desc: 'Balanced two-tone gentle alert' },
      { value: 'SOFT_PING', icon: '✨', label: 'Soft Ping', desc: 'Clean crystal-like single ping' },
      { value: 'BELL_RING', icon: '🛎️', label: 'Office Bell', desc: 'Crisp double desk bell' },
      { value: 'DIGITAL_POP', icon: '⚡', label: 'Digital Pop', desc: 'Modern quick rising tone' },
      { value: 'WARM_MARIMBA', icon: '🎶', label: 'Warm Marimba', desc: 'Friendly three-note melody' },
      { value: 'GENTLE_DROP', icon: '💧', label: 'Water Drop', desc: 'Subtle soft descending drop' },
      { value: 'GLASS_CHIME', icon: '💎', label: 'Glass Chime', desc: 'Airy high harmonic sparkle' },
      { value: 'BRIGHT_DING', icon: '🔆', label: 'Bright Ding', desc: 'Clear reception bell ding' },
      { value: 'SONAR_PULSE', icon: '📡', label: 'Sonar Pulse', desc: 'Smooth deep modern ping' },
      { value: 'HAPPY_CHORD', icon: '🎵', label: 'Happy Chord', desc: 'Warm uplifting major chord' },
      { value: 'SOFT_KNOCK', icon: '🪵', label: 'Soft Knock', desc: 'Subtle minimal wood tap' },
      { value: 'EXECUTIVE_ALERT', icon: '📢', label: 'Executive Alert', desc: 'Polished triple ascending tone' }
    ]
  },
  SETTINGS: {
    DEFAULT_FISCAL_YEAR: '2026-2027',
    DEFAULT_LOGIN_TAGLINE: 'Enterprise Project Management & PWD Tracking Platform',
    DEFAULT_LOGIN_FOOTER: '© 2026 Gujarat PWD. All rights reserved.',
    DEFAULT_LOGO_PATH: 'assets/logo.jpg',
    LOGO_MAX_SIZE_BYTES: 2 * 1024 * 1024,
    LOGO_ALLOWED_TYPES: ['image/png', 'image/jpeg', 'image/jpg', 'image/webp'],
    LOGO_INVALID_TYPE_MSG: 'Please select a PNG, JPG, or WEBP image file.',
    LOGO_TOO_LARGE_MSG: 'Logo image must be 2 MB or smaller.',
    SAVED_MSG: 'Application settings saved successfully!',
    LOGO_UPLOADED_MSG: 'Application logo updated successfully!',
    LOGO_RESET_MSG: 'Application logo reset to default.',
    LOGO_RESET_CONFIRM_MSG: 'Reset the application logo back to the default logo?',
    NAME_REQUIRED_MSG: 'Application Name is required.',
    ORG_REQUIRED_MSG: 'Organization / Department Title is required.',
    FISCAL_YEARS: ['2024-2025', '2025-2026', '2026-2027', '2027-2028', '2028-2029']
  },
  AI: {
    DEFAULT_NAME: 'KRS AI Assistant',
    PROVIDERS: [
      { value: 'AUTO', icon: '🪄', label: 'Auto-Detect (Any Key)', model: '', desc: 'Automatically detects Groq, Gemini, OpenRouter, OpenAI, Claude, or xAI from your key' },
      { value: 'BUILT_IN', icon: '⚡', label: 'Built-in (Free, No Key)', model: 'live-db-engine', desc: 'Instant RBAC-filtered answers directly from your database' },
      { value: 'GROQ', icon: '🚀', label: 'Groq (Free Tier, Fastest)', model: 'llama-3.3-70b-versatile', desc: 'Ultra-fast chat replies via gsk_... key' },
      { value: 'GEMINI', icon: '✨', label: 'Google Gemini', model: 'gemini-2.5-flash', desc: 'Google AI Studio via AIza... key' },
      { value: 'OPENROUTER', icon: '🌐', label: 'OpenRouter (:free)', model: 'meta-llama/llama-3.3-70b-instruct:free', desc: 'Rotating free open models via sk-or-... key' },
      { value: 'OPENAI', icon: '🧠', label: 'OpenAI (GPT)', model: 'gpt-4o-mini', desc: 'OpenAI API via sk-... key' },
      { value: 'ANTHROPIC', icon: '🏛️', label: 'Anthropic Claude', model: 'claude-3-5-haiku-latest', desc: 'Claude Messages API via sk-ant-... key' },
      { value: 'CUSTOM', icon: '🔌', label: 'Custom HTTPS Endpoint', model: 'gpt-4o-mini', desc: 'Any OpenAI-compatible provider (Mistral, DeepSeek, Together, Perplexity, etc.)' }
    ],
    MODEL_PRESETS: {
      AUTO: [],
      BUILT_IN: ['live-db-engine'],
      GROQ: ['llama-3.3-70b-versatile', 'llama-3.1-8b-instant', 'gemma2-9b-it'],
      GEMINI: ['gemini-2.5-flash', 'gemini-2.0-flash', 'gemini-2.5-flash-lite'],
      OPENROUTER: ['meta-llama/llama-3.3-70b-instruct:free', 'google/gemma-3-27b-it:free', 'qwen/qwen-2.5-72b-instruct:free'],
      OPENAI: ['gpt-4o-mini', 'gpt-4.1-mini', 'gpt-4o'],
      ANTHROPIC: ['claude-3-5-haiku-latest', 'claude-3-7-sonnet-latest', 'claude-3-5-sonnet-latest'],
      XAI: ['grok-2-latest'],
      CUSTOM: ['mistral-small-latest', 'deepseek-chat', 'meta-llama/Llama-3.3-70B-Instruct-Turbo']
    } as Record<string, string[]>,
    QUICK_PROMPTS: [
      'Live summary',
      'Upcoming tender deadlines?',
      'SD / RM alerts?',
      'RAB FDR summary',
      'Negotiation pending?',
      'BG MM & EMD to SD',
      'Withheld balance?',
      'SUM, AVG, MIN, MAX RA bills',
      'Pending tasks?'
    ],
    STARTER_CARDS: [
      { icon: '📊', title: 'Live Overview', desc: 'Projects, tenders, bills, deposits & tasks', prompt: 'Give me a live summary', modules: [] as string[] },
      { icon: '📝', title: 'Tender Deadlines', desc: 'Not submitted, award % & countdowns', prompt: 'Upcoming tender deadlines?', modules: ['NEW_TENDERS'] },
      { icon: '🏦', title: 'SD / RM Alerts', desc: 'Due dates, pending deposits & DLP status', prompt: 'Any SD / RM liability alerts?', modules: ['DEPOSITS'] },
      { icon: '🧾', title: 'RA Bills & Payments', desc: 'Gross billed, net payment & latest bills', prompt: 'RA Bills summary', modules: ['RA_BILLS'] },
      { icon: '✅', title: 'Pending Tasks', desc: 'Due today, overdue & project daily tasks', prompt: 'Pending tasks for today?', modules: ['DAILY_TASKS', 'DASHBOARD'] },
      { icon: '📈', title: 'Approvals & Total EST', desc: 'Additional Manjuri sums & revised totals', prompt: 'Approvals & Total EST?', modules: ['APPROVALS', 'PROJECTS', 'DASHBOARD'] },
      { icon: '⏱️', title: 'Sub-site Time Limits', desc: 'Overdue or expiring sub-sites within 120d', prompt: 'Sub-site time limits?', modules: ['PROJECTS', 'DASHBOARD'] },
      { icon: '🏆', title: 'Highest Value Project', desc: 'Ranked by Contract + Additional EST', prompt: 'Highest value project?', modules: ['PROJECTS', 'DASHBOARD'] }
    ],
    SAVED_MSG: 'AI Assistant settings saved successfully!'
  },
  PROJECTS: {
    PAGE_TITLE: "Projects Repository",
    PAGE_SUBTITLE: "Comprehensive Master Record of Tenders, Agreements, and Status (Active & Completed)",
    TIME_LIMIT_WARNING_DAYS: 45,
    STATUS_OPTIONS: ["Running", "Completed", "Work Completed", "Delayed", "Hold", "Not Started"],
    CONSTRUCTION_TYPES: ["School", "Hospital", "Road", "Bridge", "Residential"]
  },
  TIME_LIMIT: {
    UNITS: ['Years', 'Months', 'Days'] as const,
    DEFAULT_ITEM: { scope: '', duration: null, unit: 'Months' as const }
  },
  MASTER_DATA: {
    DEFAULT_STATE: "Gujarat",
    TABS: {
      DEPARTMENT: "department",
      REF_PERSON: "ref_person",
      RELATED_TO: "related_to"
    }
  },
  PROJECT_OFFICIALS: {
    EXECUTIVE_ENGINEER: {
      TITLE: "Executive Engineer (PWD)",
      NAME: "Ramesh Patel (EE)",
      PHONE: "+91 98765 43210"
    },
    DEPUTY_EXECUTIVE_ENGINEER: {
      TITLE: "Deputy Executive Engineer",
      NAME: "Suresh Dave (DEE)",
      PHONE: "+91 97654 32109"
    }
  },
  USER_MANAGEMENT: {
    CREDENTIALS_SHARE_TEMPLATE: "Hello,\n\nHere are your login credentials for {{APP_NAME}}:\n\nLogin URL: {{URL}}\nUsername: {{USERNAME}}\nEmail: {{EMAIL}}\nPassword: {{PASSWORD}}\nRoles: {{ROLES}}\n\nPlease keep this secure.",
    REPORTED_TO_REQUIRED_MSG: "Reporting user (Reports To) is mandatory for non-SUPER_ADMIN roles.",
    TOP_LEVEL_LABEL: "Top Level (None)"
  },
  AUTH: {
    TOKEN_KEY: "auth-token",
    REMEMBER_ME_KEY: "krs_remember_me",
    REMEMBERED_USERNAME_KEY: "krs_remembered_username",
    OTP_REQUIRED_MSG: "Please enter the 6-digit verification code sent to your email.",
    OTP_RESENT_MSG: "A new verification code has been sent to your email.",
    RESET_IDENTIFIER_REQUIRED_MSG: "Please enter your username or email address.",
    RESET_PASSWORD_WEAK_MSG: "Password must be at least 8 characters and include uppercase, lowercase, a number, and a special character.",
    RESET_PASSWORD_MISMATCH_MSG: "New password and confirm password do not match.",
    SUPER_ADMIN_ROLE: "SUPER_ADMIN"
  },
  PAGE_KEYS: {
    DASHBOARD: 'DASHBOARD',
    NEW_TENDERS: 'NEW_TENDERS',
    PROJECTS: 'PROJECTS',
    RA_BILLS: 'RA_BILLS',
    DEPOSITS: 'DEPOSITS',
    APPROVALS: 'APPROVALS',
    TIME_EXTENSIONS: 'TIME_EXTENSIONS',
    DAILY_TASKS: 'DAILY_TASKS',
    COMPLETION: 'COMPLETION',
    USER_MANAGEMENT: 'USER_MANAGEMENT',
    ROLE_MANAGEMENT: 'ROLE_MANAGEMENT',
    MASTER_DATA: 'MASTER_DATA',
    ERROR_LOGS: 'ERROR_LOGS',
    EMAIL_SETTINGS: 'EMAIL_SETTINGS',
    DB_BACKUP: 'DB_BACKUP',
    ACTIVITY_LOG: 'ACTIVITY_LOG',
    SETTINGS: 'SETTINGS'
  },
  ACTION_KEYS: {
    VIEW: 'VIEW',
    CREATE: 'CREATE',
    EDIT: 'EDIT',
    DELETE: 'DELETE',
    EXPORT: 'EXPORT',
    UPLOAD: 'UPLOAD'
  },
  RBAC: {
    ACCESS_DENIED_MSG: "You do not have permission to access that page.",
    NO_ACCESS_MSG: "No pages are currently assigned to your account. Please contact your administrator.",
    ROLE_SAVED_MSG: "Role permissions updated successfully.",
    USER_SAVED_MSG: "User permission overrides updated successfully.",
    SUPER_ADMIN_NOTE: "SUPER_ADMIN retains full unrestricted access to every module and action.",
    PAGE_ICON_URLS: {
      DASHBOARD: KRS_ICONS.DASHBOARD,
      NEW_TENDERS: KRS_ICONS.NEW_TENDERS,
      PROJECTS: KRS_ICONS.PROJECTS,
      RA_BILLS: KRS_ICONS.RA_BILLS,
      RAB_FDR: KRS_ICONS.RA_BILLS,
      DEPOSITS: KRS_ICONS.DEPOSITS,
      USER_MANAGEMENT: KRS_ICONS.USER_MANAGEMENT,
      ROLE_MANAGEMENT: KRS_ICONS.ROLE_MANAGEMENT,
      MASTER_DATA: KRS_ICONS.MASTER_DATA,
      ERROR_LOGS: KRS_ICONS.ERROR_LOGS,
      ACTIVITY_LOG: KRS_ICONS.ERROR_LOGS,
      EMAIL_SETTINGS: KRS_ICONS.EMAIL_SETTINGS,
      DB_BACKUP: KRS_ICONS.DB_BACKUP,
      SETTINGS: KRS_ICONS.SETTINGS
    } as Record<string, string>,
    PAGE_LABELS: {
      DASHBOARD: 'Dashboard',
      NEW_TENDERS: 'New Tender',
      PROJECTS: 'Projects',
      RA_BILLS: 'RA Bills',
      DEPOSITS: 'Deposits',
      APPROVALS: 'Approvals',
      TIME_EXTENSIONS: 'Time Extensions',
      DAILY_TASKS: 'Daily Tasks',
      COMPLETION: 'Completion',
      USER_MANAGEMENT: 'User Management',
      ROLE_MANAGEMENT: 'Role Management',
      MASTER_DATA: 'Master Data',
      ERROR_LOGS: 'System Error Logs',
      EMAIL_SETTINGS: 'Email & 2FA Settings',
      DB_BACKUP: 'Database Backup',
      ACTIVITY_LOG: 'Activity Log',
      SETTINGS: 'Settings'
    } as Record<string, string>,
    PAGE_ICONS: {
      DASHBOARD: '📊',
      NEW_TENDERS: '📝',
      PROJECTS: '🏗️',
      RA_BILLS: '💰',
      DEPOSITS: '🏦',
      APPROVALS: '✅',
      TIME_EXTENSIONS: '⏱️',
      DAILY_TASKS: '📋',
      COMPLETION: '🎓',
      USER_MANAGEMENT: '👥',
      ROLE_MANAGEMENT: '🛡️',
      MASTER_DATA: '🗂️',
      ERROR_LOGS: '🚨',
      EMAIL_SETTINGS: '📧',
      DB_BACKUP: '🗄️',
      ACTIVITY_LOG: '📜',
      SETTINGS: '⚙️'
    } as Record<string, string>,
    MODULE_SECTIONS: [
      { key: 'OVERVIEW', label: 'Overview', pages: ['DASHBOARD'] },
      { key: 'PROJECTS', label: 'Projects & Billing', pages: ['NEW_TENDERS', 'PROJECTS', 'RA_BILLS', 'DEPOSITS', 'APPROVALS', 'TIME_EXTENSIONS'] },
      { key: 'FIELD', label: 'Field Operations', pages: ['DAILY_TASKS'] },
      { key: 'FINANCE', label: 'Finance', pages: ['COMPLETION'] },
      { key: 'ADMIN', label: 'Admin, Audit & Settings', pages: ['USER_MANAGEMENT', 'ROLE_MANAGEMENT', 'MASTER_DATA', 'ERROR_LOGS', 'EMAIL_SETTINGS', 'DB_BACKUP', 'ACTIVITY_LOG', 'SETTINGS'] }
    ] as ReadonlyArray<{ key: string; label: string; pages: readonly string[] }>,
    ACTION_ORDER: ['VIEW', 'CREATE', 'EDIT', 'DELETE', 'EXPORT', 'UPLOAD'] as const,
    ROUTE_BY_PAGE: [
      { page: 'DASHBOARD', route: '/dashboard' },
      { page: 'NEW_TENDERS', route: '/new-tenders' },
      { page: 'PROJECTS', route: '/projects' },
      { page: 'RA_BILLS', route: '/ra-bills' },
      { page: 'DEPOSITS', route: '/deposits' },
      { page: 'APPROVALS', route: '/approvals' },
      { page: 'TIME_EXTENSIONS', route: '/eot' },
      { page: 'DAILY_TASKS', route: '/daily-tasks' },
      { page: 'COMPLETION', route: '/completion' },
      { page: 'USER_MANAGEMENT', route: '/admin/users' },
      { page: 'ROLE_MANAGEMENT', route: '/admin/roles' },
      { page: 'MASTER_DATA', route: '/admin/master-data' },
      { page: 'ERROR_LOGS', route: '/admin/error-logs' },
      { page: 'EMAIL_SETTINGS', route: '/admin/email-settings' },
      { page: 'DB_BACKUP', route: '/admin/db-backup' },
      { page: 'ACTIVITY_LOG', route: '/admin/activity-log' },
      { page: 'SETTINGS', route: '/settings' }
    ]
  },
  TENDERS_DEPOSITS: {
    EMD_STATUS_OPTIONS: ['Pending', 'Released', 'NA', 'Converted into SD'] as const,
    SD_MODE_OPTIONS: [
      { value: 'FDR', label: 'FDR (Fixed Deposit Receipt)' },
      { value: 'DD', label: 'DD (Demand Draft)' },
      { value: 'ONLINE', label: 'Online Payment' },
      { value: 'BG', label: 'Bank Guarantee (BG)' }
    ] as ReadonlyArray<{ value: string; label: string }>,
    SD_BG_TYPE_OPTIONS: [
      { value: 'FULL_BG', label: 'Full BG (100% SD)' },
      { value: 'BG_MM', label: 'BG with Margin Money (BG MM)' }
    ] as ReadonlyArray<{ value: string; label: string }>,
    SD_STATUS_OPTIONS: ['Pending', 'Submitted', 'Released'] as const,
    DLP_BASIS_OPTIONS: [
      { value: 'WORK_COMPLETION', label: 'Work Completion Date' },
      { value: 'WORK_ORDER', label: 'Work Order Date' },
      { value: 'SITE_POSSESSION', label: 'Site Possession Date' }
    ] as ReadonlyArray<{ value: string; label: string }>,
    NEGOTIATION_DONE_OPTIONS: ['No', 'Pending', 'Yes'] as const,
    RAB_FDR_STATUS_OPTIONS: ['Pending', 'Submitted', 'Released'] as const,
    RAB_FDR_RELEASE_BASIS_OPTIONS: [
      { value: 'SUBMISSION_DATE', label: 'Submission Date' },
      { value: 'MATURITY_DATE', label: 'Maturity Date' },
      { value: 'BILL_DATE', label: 'RA Bill Date' },
      { value: 'WORK_COMPLETION', label: 'Work Completion Date' },
      { value: 'DLP_END', label: 'DLP End Date' },
      { value: 'MANUAL', label: 'Manual Date Only' }
    ] as ReadonlyArray<{ value: string; label: string }>,
    TASK_STATUS_OPTIONS: ['Pending', 'In Progress', 'Completed'] as const,
    WITHHELD_STATUS_OPTIONS: ['Not Released', 'Released'] as const,
    TENDER_RESULT_OPTIONS: ['Result Pending', 'Awarded', 'Not Awarded'] as const,
    SUBMISSION_STATUS_OPTIONS: ['Not Submitted', 'Submitted'] as const,
    SUBMISSION_FILTER_OPTIONS: [
      { value: 'ALL', label: 'All' },
      { value: 'NOT_SUBMITTED', label: 'Not Submitted' },
      { value: 'DUE_7D', label: 'Due in 7 Days' },
      { value: 'LAST_DAY_TODAY', label: 'Last Day Today' },
      { value: 'OVERDUE', label: 'Submission Date Over' }
    ] as ReadonlyArray<{ value: string; label: string }>,
    OUR_POSITION_OPTIONS: ['L-1', 'L-2', 'L-3', 'L-4', 'L-5', 'L-6', 'Other'] as const,
    DEPOSIT_SORT_OPTIONS: [
      { value: 'DEFAULT', label: 'Default (Project Name)' },
      { value: 'RELEASE_DATE_ASC', label: 'Date of Release (Oldest First)' },
      { value: 'RELEASE_DATE_DESC', label: 'Date of Release (Newest First)' },
      { value: 'LIABILITY_END_ASC', label: 'Liability End Date (Oldest First)' },
      { value: 'LIABILITY_END_DESC', label: 'Liability End Date (Newest First)' }
    ] as ReadonlyArray<{ value: string; label: string }>,
    DEPOSIT_STATUS_OPTIONS: ['Pending', 'Received', 'Not Received'] as const,
    DEPOSIT_TYPE_OPTIONS: [
      { value: 'EMD', label: 'EMD' },
      { value: 'RM_FIRST', label: 'RM (First)' },
      { value: 'RM_LAST', label: 'RM (Last)' },
      { value: 'SD', label: 'SD (Security Deposit)' },
      { value: 'ADDITIONAL_SD', label: 'Additional SD' },
      { value: 'WITHHELD', label: 'Withheld' }
    ] as ReadonlyArray<{ value: string; label: string }>,
    RM_LAST_CONDITION_OPTIONS: [
      'After Liability Period',
      'Against FDR'
    ] as const,
    APPROVAL_TYPE_OPTIONS: [
      'Additional Amount',
      'Extra Work / Excess Amount',
      'Price Escalation',
      'Time Extension',
      'Other'
    ] as const,
    ALERT_LABELS: {
      OVERDUE: 'Overdue (>30d past end date)',
      DUE: 'Due for Release',
      UPCOMING_30: 'Due in ≤ 30 days',
      UPCOMING_60: 'Due in ≤ 60 days'
    } as Record<string, string>,
    EMD_RELEASE_DATE_REQUIRED_MSG: 'EMD Release Date is required when EMD Status is Released.',
    WITHHELD_RELEASE_DATE_REQUIRED_MSG: 'Withheld Release Date is required when Withheld Status is Released.',
    SD_RELEASE_DATE_REQUIRED_MSG: 'SD Release Date is required when SD Released is checked.',
    RM_FIRST_RELEASE_DATE_REQUIRED_MSG: 'First RM Release Date is required when First RM status is Received.',
    RM_LAST_RELEASE_DATE_REQUIRED_MSG: 'Last RM Release Date is required when Last RM status is Received.',
    DEPOSIT_RELEASE_DATE_REQUIRED_MSG: 'Date of Release is required when Status is Received.',
    AWARD_CONFIRM_MSG: 'Move this tender to Projects?',
    ROLLBACK_TITLE: 'Move Back to New Tender',
    ROLLBACK_CONFIRM_MSG: 'Move this project back to the New Tender tab as Result Pending?',
    SUBMITTED_ON_REQUIRED_MSG: 'Submitted On date & time is required when Submission Status is Submitted.',
    RESULT_REQUIRES_SUBMISSION_MSG: 'Tender Result can only be selected after Submission Status is Submitted.',
    AWARD_REQUIRES_SUBMISSION_MSG: 'Mark this tender as Submitted before awarding it to Projects.',
    EXCEL_FILE_ONLY_MSG: 'Please select an Excel (.xlsx or .xls) file.'
  },
  RA_BILL_CHECKLIST: {
    LABELS: {
      COST_OF_WO: 'Cost of W.O.',
      ADDITIONAL_COST_OF_WO: 'Additional Cost of W.O.',
      TOTAL_COST_OF_WO: 'Total Cost of W.O.'
    }
  },
  FILE_UPLOAD: {
    MAX_SIZE_MB: 25,
    MAX_SIZE_BYTES: 25 * 1024 * 1024,
    ALLOWED_EXTENSIONS: ['pdf', 'png', 'jpg', 'jpeg', 'webp', 'doc', 'docx', 'xls', 'xlsx', 'txt', 'csv'],
    ACCEPT_ATTR: '.pdf,.png,.jpg,.jpeg,.webp,.doc,.docx,.xls,.xlsx,.txt,.csv',
    INVALID_TYPE_MSG: 'Unsupported file type. Allowed: PDF, images (PNG/JPG/WEBP), Office files (DOC/DOCX/XLS/XLSX), TXT, CSV.',
    TOO_LARGE_MSG: 'File size exceeds the maximum allowed limit (25 MB).',
    DOWNLOAD_FAILED_MSG: 'Failed to open or download file.'
  },
  CONFIRM_DIALOG: {
    DEFAULT_TITLE: 'Confirm Action',
    DEFAULT_CONFIRM_TEXT: 'Confirm',
    DEFAULT_CANCEL_TEXT: 'Cancel',
    DELETE_TITLE: 'Confirm Deletion',
    REMOVE_TITLE: 'Remove File',
    AWARD_TITLE: 'Award Tender'
  },
  DB_BACKUP: {
    PAGE_TITLE: 'Database Backup & Restore',
    PAGE_SUBTITLE: 'Download full PostgreSQL SQL backups (stored in S3 first), schedule automatic S3 backups, restore atomically, and audit full history.',
    SQL_ONLY_MSG: 'Please select a .sql backup file.',
    RESTORE_CONFIRM_TITLE: 'Restore Full Database',
    RESTORE_CONFIRM_MSG: 'Restoring from "{{FILE}}" will replace current application data inside a single transaction (auto-rolled back on any error). Continue?',
    DELETE_HISTORY_MSG: 'Delete this backup history entry and its stored snapshot file?',
    BACKUP_DOWNLOADED_MSG: 'Full SQL backup stored in S3 and downloaded successfully!',
    SCHEDULER_SAVED_MSG: 'Auto S3 backup scheduler configuration saved successfully!',
    SCHEDULER_RUN_SUCCESS_MSG: 'Scheduled S3 backup completed and saved to history!',
    SCHEDULER_TITLE: 'Auto S3 Backup Scheduler Configuration',
    SCHEDULER_DISABLED_NOTE: 'Scheduler is currently OFF. Automatic S3 backups will not run until enabled and saved.',
    SCHEDULER_FREQUENCIES: [
      { value: 'DAILY', label: 'Daily' },
      { value: 'WEEKLY', label: 'Weekly' },
      { value: 'HOURLY', label: 'Every N Hours' }
    ],
    SCHEDULER_DAYS: [
      { value: 'MONDAY', label: 'Monday' },
      { value: 'TUESDAY', label: 'Tuesday' },
      { value: 'WEDNESDAY', label: 'Wednesday' },
      { value: 'THURSDAY', label: 'Thursday' },
      { value: 'FRIDAY', label: 'Friday' },
      { value: 'SATURDAY', label: 'Saturday' },
      { value: 'SUNDAY', label: 'Sunday' }
    ],
    SCHEDULER_TIMEZONES: [
      { value: 'Asia/Kolkata', label: 'IST (Asia/Kolkata)' },
      { value: 'UTC', label: 'UTC' },
      { value: 'Asia/Dubai', label: 'GST (Asia/Dubai)' },
      { value: 'Asia/Singapore', label: 'SGT (Asia/Singapore)' },
      { value: 'Europe/London', label: 'GMT/BST (Europe/London)' },
      { value: 'America/New_York', label: 'EST/EDT (America/New_York)' }
    ],
    DEFAULT_TIMEZONE: 'Asia/Kolkata',
    DEFAULT_TIME: '02:00',
    DEFAULT_FREQUENCY: 'DAILY',
    DEFAULT_DAY: 'SUNDAY',
    DEFAULT_INTERVAL_HOURS: 24
  },
  EMAIL_ADMIN: {
    DEFAULT_DAILY_LIMIT: 300,
    TABS: {
      CONFIG: "config",
      TEMPLATES: "templates",
      LOGS: "logs"
    },
    SAMPLE_PREVIEW_VARS: {
      USERNAME: "SuperAdmin",
      OTP_CODE: "482915",
      EXPIRY_MINUTES: "10"
    }
  },
  MESSAGES: {
    HTTP_ERRORS: {
      STATUS_0: "Cannot connect to server. Please check your connection.",
      STATUS_401: "Session expired. Please login again.",
      STATUS_403: "You do not have permission to perform this action.",
      STATUS_404: "The requested resource was not found.",
      STATUS_409: "A conflict occurred. The record may already exist.",
      STATUS_500: "Server error. Please try again later.",
      DEFAULT_ERROR: "Something went wrong. Please try again."
    },
    SUCCESS: {
      DEFAULT_CREATE: "Record created successfully!",
      DEFAULT_UPDATE: "Record updated successfully!",
      DEFAULT_DELETE: "Record deleted successfully!",
      PASSWORD_CHANGED_SELF: "Your password was updated successfully. Please login again with your new password.",
      PROFILE_CHANGED_SELF: "Your profile was updated successfully. Please login again to apply the changes.",
      LOGIN_SUCCESS: "Login successful for {{USERNAME}} [{{ROLE}}]",
      LOGOUT_SUCCESS: "Sign out complete for {{USERNAME}}"
    },
    VALIDATION: {
      DEPARTMENT_NAME_REQUIRED: "Department Name is required to save the project.",
      TENDER_ID_REQUIRED: "Tender ID is required to save the project.",
      HEADER_REQUIRED_FIELDS: "Please fill the required Tender Header fields: Department Name and Tender ID.",
      DUPLICATE_TENDER_ID: "Tender ID already exists. Please enter a unique Tender ID.",
      LOCATION_BLOCK_REQUIRED: "Block / Taluka is required.",
      LOCATION_SCHOOL_ID_REQUIRED: "School ID is required.",
      LOCATION_SCHOOL_NAME_REQUIRED: "School Name is required.",
      LOCATION_REQUIRED_FIELDS: "Please fill the required sub-site fields: Block, School ID, and School Name.",
      LOCATION_START_DATE_BEFORE_WO: "Site Start Date cannot be earlier than the project Work Order Date ({{WO_DATE}}).",
      WITHHELD_RELEASE_MISMATCH: "Warning: Entered Withheld Release (₹{{ENTERED}}) does not match Available Withheld (₹{{AVAILABLE}}). Difference: ₹{{DIFF}} pending.",
      WITHHELD_RELEASE_EXCEEDS: "Warning: Entered Withheld Release (₹{{ENTERED}}) exceeds Available Withheld (₹{{AVAILABLE}}) by ₹{{DIFF}}."
    }
  }
};
