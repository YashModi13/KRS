package com.krs.backend.services;

import com.krs.backend.models.Approval;
import com.krs.backend.models.DailyTask;
import com.krs.backend.models.DbBackupConfig;
import com.krs.backend.models.DbBackupHistory;
import com.krs.backend.models.DepartmentMaster;
import com.krs.backend.models.EmailLog;
import com.krs.backend.models.NewTender;
import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectDeposit;
import com.krs.backend.models.ProjectLocation;
import com.krs.backend.models.RaBill;
import com.krs.backend.models.SystemErrorLog;
import com.krs.backend.models.TodoGoal;
import com.krs.backend.repositories.ApprovalRepository;
import com.krs.backend.repositories.DailyTaskRepository;
import com.krs.backend.repositories.DbBackupConfigRepository;
import com.krs.backend.repositories.DbBackupHistoryRepository;
import com.krs.backend.repositories.DepartmentMasterRepository;
import com.krs.backend.repositories.EmailLogRepository;
import com.krs.backend.repositories.EmailTemplateRepository;
import com.krs.backend.repositories.NewTenderRepository;
import com.krs.backend.repositories.ProjectDepositRepository;
import com.krs.backend.repositories.ProjectDocumentRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.repositories.RaBillRepository;
import com.krs.backend.repositories.RefPersonMasterRepository;
import com.krs.backend.repositories.RelatedToMasterRepository;
import com.krs.backend.repositories.SystemErrorLogRepository;
import com.krs.backend.repositories.TodoGoalRepository;
import com.krs.backend.repositories.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * OOM-safe, RBAC-filtered, DB-aggregated AI context and Built-in query engine.
 * Every query uses parameterized JPQL aggregates (COUNT/SUM/GROUP BY) or bounded PageRequest LIMIT queries.
 * Zero unbounded findAll() scans are performed on transactional tables.
 */
@Service
public class AiDbContextService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter TZ_SHORT_FMT = DateTimeFormatter.ofPattern("z", Locale.ENGLISH);
    private static final Pattern LIMIT_PATTERN = Pattern.compile("\\b(?:top|last|latest|first|recent|only|show)\\s+(\\d{1,2})\\b");
    private static final Pattern RECORDS_LIMIT_PATTERN = Pattern.compile("\\b(\\d{1,2})\\s+(?:records?|rows?|projects?|tenders?|bills?|deposits?|tasks?|logs?|entries?)\\b");
    private static final Map<String, Pattern> WORD_PATTERN_CACHE = new ConcurrentHashMap<>();

    private static final int DEFAULT_LIST_LIMIT = 10;
    private static final int MAX_LIST_LIMIT = 25;

    // Strictly unique stopwords (zero duplicates allowed in Set.of)
    private static final Set<String> STOP_WORDS = Set.of(
            "what", "which", "when", "where", "who", "whom", "whose", "why", "how",
            "is", "are", "was", "were", "be", "been", "being", "am",
            "the", "a", "an", "of", "in", "on", "at", "to", "for", "from", "by", "with", "about", "into",
            "me", "my", "our", "your", "i", "we", "you", "it", "its", "this", "that", "these", "those",
            "show", "give", "tell", "get", "fetch", "find", "list", "check", "please", "plz", "can", "could",
            "do", "does", "did", "have", "has", "had", "will", "would", "any", "all", "details", "detail", "info",
            "only", "last", "latest", "first", "recent", "top", "records", "record", "rows", "row",
            "hai", "hain", "ka", "ki", "ke", "ko", "se", "mein", "kya", "batao", "dikhao", "de", "che", "chhe"
    );

    private static final Set<String> GENERIC_MODULE_WORDS = Set.of(
            "tender", "tenders", "project", "projects", "bill", "bills", "deposit", "deposits",
            "task", "tasks", "alert", "alerts", "approval", "approvals", "backup", "error", "logs",
            "user", "users", "role", "roles", "status", "summary", "today", "pending", "deadline", "deadlines",
            "running", "completed", "complete", "delayed", "hold", "overview", "report", "highest", "lowest",
            "largest", "smallest", "total", "value", "amount", "count", "time", "limit", "limits", "sites", "site",
            "sub", "withheld", "emd", "rm", "sd", "dlp", "liability", "manjuri", "additional", "est", "gross", "net",
            "balance", "remaining", "need", "want", "received", "released", "left", "due", "money", "rupees"
    );

    private final ProjectRepository projectRepository;
    private final ApprovalRepository approvalRepository;
    private final NewTenderRepository newTenderRepository;
    private final RaBillRepository raBillRepository;
    private final ProjectDepositRepository depositRepository;
    private final ProjectDocumentRepository documentRepository;
    private final TodoGoalRepository todoGoalRepository;
    private final DailyTaskRepository dailyTaskRepository;
    private final UserRepository userRepository;
    private final SystemErrorLogRepository errorLogRepository;
    private final DbBackupHistoryRepository backupHistoryRepository;
    private final DbBackupConfigRepository backupConfigRepository;
    private final EmailLogRepository emailLogRepository;
    private final EmailTemplateRepository emailTemplateRepository;
    private final DepartmentMasterRepository departmentMasterRepository;
    private final RefPersonMasterRepository refPersonMasterRepository;
    private final RelatedToMasterRepository relatedToMasterRepository;
    private final DepositService depositService;
    private final NewTenderService newTenderService;
    private final RabFdrService rabFdrService;
    private final AiAnalyticsQueryService analyticsQueryService;
    private final AiSmartSearchService smartSearchService;

    public AiDbContextService(
            ProjectRepository projectRepository,
            ApprovalRepository approvalRepository,
            NewTenderRepository newTenderRepository,
            RaBillRepository raBillRepository,
            ProjectDepositRepository depositRepository,
            ProjectDocumentRepository documentRepository,
            TodoGoalRepository todoGoalRepository,
            DailyTaskRepository dailyTaskRepository,
            UserRepository userRepository,
            SystemErrorLogRepository errorLogRepository,
            DbBackupHistoryRepository backupHistoryRepository,
            DbBackupConfigRepository backupConfigRepository,
            EmailLogRepository emailLogRepository,
            EmailTemplateRepository emailTemplateRepository,
            DepartmentMasterRepository departmentMasterRepository,
            RefPersonMasterRepository refPersonMasterRepository,
            RelatedToMasterRepository relatedToMasterRepository,
            DepositService depositService,
            NewTenderService newTenderService,
            RabFdrService rabFdrService,
            AiAnalyticsQueryService analyticsQueryService,
            AiSmartSearchService smartSearchService
    ) {
        this.projectRepository = projectRepository;
        this.approvalRepository = approvalRepository;
        this.newTenderRepository = newTenderRepository;
        this.raBillRepository = raBillRepository;
        this.depositRepository = depositRepository;
        this.documentRepository = documentRepository;
        this.todoGoalRepository = todoGoalRepository;
        this.dailyTaskRepository = dailyTaskRepository;
        this.userRepository = userRepository;
        this.errorLogRepository = errorLogRepository;
        this.backupHistoryRepository = backupHistoryRepository;
        this.backupConfigRepository = backupConfigRepository;
        this.emailLogRepository = emailLogRepository;
        this.emailTemplateRepository = emailTemplateRepository;
        this.departmentMasterRepository = departmentMasterRepository;
        this.refPersonMasterRepository = refPersonMasterRepository;
        this.relatedToMasterRepository = relatedToMasterRepository;
        this.depositService = depositService;
        this.newTenderService = newTenderService;
        this.rabFdrService = rabFdrService;
        this.analyticsQueryService = analyticsQueryService;
        this.smartSearchService = smartSearchService;
    }

    public static String formatZoneLabel(ZoneId userZone) {
        ZoneId zone = userZone != null ? userZone : ZoneId.systemDefault();
        ZonedDateTime zdt = ZonedDateTime.now(zone);
        String abbr = zdt.format(TZ_SHORT_FMT);
        String offset = zdt.getOffset().getId();
        if ("Z".equals(offset)) {
            offset = "+00:00";
        }
        return abbr + " (" + zone.getId() + ", UTC" + offset + ")";
    }

    @Transactional(readOnly = true)
    public String buildContextForUser(String username, Set<String> allowedViewPages) {
        return buildContextForUser(username, allowedViewPages, ZoneId.systemDefault());
    }

    @Transactional(readOnly = true)
    public String buildContextForUser(String username, Set<String> allowedViewPages, ZoneId userZone) {
        ZoneId zone = userZone != null ? userZone : ZoneId.systemDefault();
        LocalDateTime nowUser = LocalDateTime.now(zone);
        LocalDate today = nowUser.toLocalDate();
        Map<String, String> deptNames = loadDepartmentMapBounded();
        StringBuilder sb = new StringBuilder();

        sb.append("User System Timezone: ").append(formatZoneLabel(zone)).append("\n");
        sb.append("Current Date & Time (User Zone): ").append(nowUser.format(DT_FMT)).append("\n");
        sb.append("Today's Date (User Zone): ").append(today.format(DATE_FMT)).append("\n");
        sb.append("Logged-in User: ").append(username).append("\n");
        sb.append("Permitted VIEW Modules: ").append(allowedViewPages.isEmpty() ? "NONE" : String.join(", ", allowedViewPages)).append("\n\n");

        appendContextDomainRules(sb);

        if (canView(allowedViewPages, "PROJECTS") || canView(allowedViewPages, "DASHBOARD")) {
            appendProjectsSummary(sb, deptNames, today);
        }
        if (canView(allowedViewPages, "APPROVALS")) {
            appendApprovalsSummary(sb);
        }
        if (canView(allowedViewPages, "NEW_TENDERS")) {
            appendNewTendersSummary(sb, deptNames, zone);
        }
        if (canView(allowedViewPages, "RA_BILLS")) {
            appendRaBillsSummary(sb);
        }
        if (canView(allowedViewPages, "DEPOSITS")) {
            appendDepositsSummary(sb, zone);
        }
        if (canView(allowedViewPages, "RA_BILLS") || canView(allowedViewPages, "DEPOSITS") || canView(allowedViewPages, "DASHBOARD")) {
            appendRabFdrSummary(sb);
        }
        if (canView(allowedViewPages, "DAILY_TASKS") || canView(allowedViewPages, "DASHBOARD")) {
            appendTasksSummary(sb, username, today);
        }
        if (canView(allowedViewPages, "MASTER_DATA")) {
            appendMasterDataSummary(sb);
        }
        if (canView(allowedViewPages, "USER_MANAGEMENT")) {
            appendUsersSummary(sb);
        }
        if (canView(allowedViewPages, "ERROR_LOGS")) {
            appendErrorLogsSummary(sb, zone);
        }
        if (canView(allowedViewPages, "EMAIL_SETTINGS")) {
            appendEmailSummary(sb, today);
        }
        if (canView(allowedViewPages, "DB_BACKUP")) {
            appendBackupSummary(sb, zone);
        }
        return sb.toString();
    }

    private void appendContextDomainRules(StringBuilder sb) {
        sb.append("=== KRS BUSINESS RULES (LIST 6 UPDATED) ===\n");
        sb.append("- Timezone: Indian Standard Time (IST, Asia/Kolkata, UTC+5:30) is mandatory for ALL tender deadlines, countdowns, alerts, tasks, and activity logs.\n");
        sb.append("- Total EST Amount = Final Contract Amount (after Tender Negotiation if Done=Yes, else Quoted Amount) + Sum of all Approvals/Manjuri Additional Amounts.\n");
        sb.append("- Tender Negotiation: Original Quoted Amount & % are preserved. Final % = (Final Contract Amount - Estimated Cost) / Estimated Cost * 100. Plus=Above, Minus=Below, 0=At Par. Reduction = Quoted - Final. Latest round is final.\n");
        sb.append("- SD Modes: FDR, DD, Online Payment, Bank Guarantee (BG). For BG MM, MM FDR = BG Amount * MM % and is shown SEPARATELY (NEVER added to SD total).\n");
        sb.append("- EMD Converted into SD: status becomes 'Converted into SD', excluded from Pending EMD totals/filters, counted ONCE as SD.\n");
        sb.append("- DLP End Date = Selected base date (Work Completion Date [default] / Work Order Date / Site Possession Date) + DLP Months (month-end clamped, e.g. 31-08-2026 + 6m = 28-02-2027). If Work Completion Date is blank, show 'Work not completed'.\n");
        sb.append("- RAB FDR: FDR submitted against an RA Bill (NOT deducted from the bill when enabled). Tracked SEPARATELY from SD, RM, Contract Value, and project totals with dept-wise release rules.\n");
        sb.append("- Award % = (Awarded Submitted Tenders / Total Submitted Tenders) * 100.\n");
        sb.append("- Deposits tab tracks only entries with Amount > ₹0 (EMD, RM_FIRST, RM_LAST, SD, Additional SD, Withheld). SD and RM alerts stop once Received with Release Date.\n");
        sb.append("- Daily Tasks: User-assigned workflows linked by Workflow ID; next step unlocks automatically when the previous step is Completed.\n");
        sb.append("- Activity Log: Strictly read-only, immutable, and visible only to Admin/Super Admin (ACTIVITY_LOG VIEW permission).\n\n");
    }

    private void appendRabFdrSummary(StringBuilder sb) {
        try {
            Map<String, Object> res = rabFdrService.getAllWithSummary(null);
            @SuppressWarnings("unchecked")
            Map<String, Object> summary = (Map<String, Object>) res.get("summary");
            if (summary == null) {
                return;
            }
            sb.append("=== RAB FDR SUMMARY (SEPARATE FROM SD & RM) ===\n");
            sb.append("- Total Entries: ").append(summary.get("totalCount")).append("\n");
            sb.append("- Submitted: ").append(formatInr(asBd(summary.get("submittedAmount")))).append(" (").append(summary.get("submittedCount")).append(")\n");
            sb.append("- Pending Release: ").append(formatInr(asBd(summary.get("pendingReleaseAmount")))).append(" (").append(summary.get("pendingReleaseCount")).append(")\n");
            sb.append("- Released: ").append(formatInr(asBd(summary.get("releasedAmount")))).append(" (").append(summary.get("releasedCount")).append(")\n");
            sb.append("- Upcoming (<=30d): ").append(formatInr(asBd(summary.get("upcomingAmount")))).append(" (").append(summary.get("upcomingCount")).append(")\n");
            sb.append("- Overdue: ").append(formatInr(asBd(summary.get("overdueAmount")))).append(" (").append(summary.get("overdueCount")).append(")\n\n");
        } catch (RuntimeException ignored) {
            // Skip RAB FDR summary safely if schema/service unavailable during startup
        }
    }

    private boolean handleRabFdrIntent(StringBuilder out, String q, Set<String> allowed, int limit) {
        if (!containsAny(q, "rab fdr", "rabfdr", "fdr against ra", "ra bill fdr")) {
            return false;
        }
        if (!canView(allowed, "RA_BILLS") && !canView(allowed, "DEPOSITS") && !canView(allowed, "DASHBOARD")) {
            out.append("You do not have permission to view **RAB FDR** records.\n\n");
            return true;
        }
        Map<String, Object> res = rabFdrService.getAllWithSummary(null);
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) res.get("summary");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> allRows = (List<Map<String, Object>>) res.getOrDefault("data", List.of());

        String filterLabel = "All";
        List<Map<String, Object>> rows = allRows;
        if (containsAny(q, "overdue")) {
            filterLabel = "Overdue";
            rows = allRows.stream().filter(r -> "OVERDUE".equals(r.get("alertStatus"))).toList();
        } else if (containsAny(q, "upcoming", "due soon")) {
            filterLabel = "Upcoming (≤30d)";
            rows = allRows.stream().filter(r -> "UPCOMING".equals(r.get("alertStatus"))).toList();
        } else if (containsAny(q, "released")) {
            filterLabel = "Released";
            rows = allRows.stream().filter(r -> "Released".equalsIgnoreCase(String.valueOf(r.get("status")))).toList();
        } else if (containsAny(q, "submitted")) {
            filterLabel = "Submitted";
            rows = allRows.stream().filter(r -> "Submitted".equalsIgnoreCase(String.valueOf(r.get("status")))).toList();
        } else if (containsAny(q, "pending")) {
            filterLabel = "Pending Release";
            rows = allRows.stream().filter(r -> !"Released".equalsIgnoreCase(String.valueOf(r.get("status")))).toList();
        }

        out.append("### RAB FDR — ").append(filterLabel).append(" (Separate from SD & RM)\n");
        if (summary != null) {
            out.append("| Bucket | Count | Amount |\n| --- | --- | --- |\n");
            out.append("| Submitted | ").append(summary.get("submittedCount")).append(" | **").append(formatInr(asBd(summary.get("submittedAmount")))).append("** |\n");
            out.append("| Pending Release | ").append(summary.get("pendingReleaseCount")).append(" | **").append(formatInr(asBd(summary.get("pendingReleaseAmount")))).append("** |\n");
            out.append("| Released | ").append(summary.get("releasedCount")).append(" | **").append(formatInr(asBd(summary.get("releasedAmount")))).append("** |\n");
            out.append("| Upcoming (≤30d) | ").append(summary.get("upcomingCount")).append(" | **").append(formatInr(asBd(summary.get("upcomingAmount")))).append("** |\n");
            out.append("| Overdue | ").append(summary.get("overdueCount")).append(" | **").append(formatInr(asBd(summary.get("overdueAmount")))).append("** |\n");
        }
        if (rows.isEmpty()) {
            out.append("\nNo matching **").append(filterLabel).append("** RAB FDR entries found.\n\n");
            return true;
        }
        out.append("\n**Matching Entries (").append(rows.size()).append("):**\n");
        out.append("| Project | RA Bill | FDR Amt | Due Date | Status |\n| --- | --- | --- | --- | --- |\n");
        rows.stream().limit(limit).forEach(r -> out.append("| ")
                .append(r.getOrDefault("projectName", "-")).append(" | ")
                .append(r.getOrDefault("raBillNo", "-")).append(" | **")
                .append(formatInr(asBd(r.get("fdrAmount")))).append("** | ")
                .append(r.get("releaseDueDate") != null ? r.get("releaseDueDate") : "Not Set").append(" | ")
                .append(r.getOrDefault("status", "Pending")).append(" |\n"));
        out.append("\n");
        return true;
    }

    private boolean handleActivityLogIntent(StringBuilder out, String q, Set<String> allowed) {
        if (!containsAny(q, "activity log", "activity logs", "audit log", "who changed", "who edited", "who deleted")) {
            return false;
        }
        if (!canView(allowed, "ACTIVITY_LOG")) {
            out.append("You do not have permission to view the **Activity Log**. Only **Admin / Super Admin** can access the read-only audit trail.\n\n");
            return true;
        }
        out.append("### User Activity Log (Admin Only · Read-Only)\n");
        out.append("For security and immutability, open **`/admin/activity-log`** to search and filter entries by **Date Range, User, Module, Project, and Action** (all timestamps in **IST**, with Old → New field diffs and Browser / Device info).\n\n");
        return true;
    }

    private boolean handleNegotiationIntent(StringBuilder out, String q, Set<String> allowed, int limit) {
        if (!containsAny(q, "negotiation", "negotiated", "quoted vs final", "reduction")) {
            return false;
        }
        if (!canView(allowed, "PROJECTS") && !canView(allowed, "DASHBOARD")) {
            out.append("You do not have permission to view **Projects / Negotiation** details.\n\n");
            return true;
        }
        long pendingCount = projectRepository.countNegotiationPending();
        Object[] doneStats = unwrapSingleRow(projectRepository.summarizeCompletedNegotiations());
        long doneCount = toLong(doneStats, 0);
        BigDecimal totalReduction = toBd(doneStats, 1);

        boolean filterPending = containsAny(q, "pending");
        String state = filterPending ? "Pending" : "Yes";
        List<Project> rows = projectRepository.findByNegotiationStateBounded(state, PageRequest.of(0, limit));

        out.append("### Tender Negotiation Summary\n");
        out.append("| Metric | Value |\n| --- | --- |\n");
        out.append("| Negotiation Completed (Yes) | **").append(doneCount).append("** |\n");
        out.append("| Negotiation Pending | **").append(pendingCount).append("** |\n");
        out.append("| Total Reduction in Negotiation | **").append(formatInr(totalReduction)).append("** |\n");
        if (!rows.isEmpty()) {
            out.append("\n**").append(filterPending ? "Negotiation Pending" : "Negotiated").append(" Projects:**\n");
            out.append("| Project | Quoted | Final Contract | Reduction |\n| --- | --- | --- | --- |\n");
            for (Project p : rows) {
                BigDecimal quoted = p.getQuotedCost() != null ? p.getQuotedCost() : safeBd(p.getTenderedCost());
                out.append("| ").append(firstNonBlank(p.getPackageNo(), p.getTenderId(), "-"))
                        .append(" | ").append(formatInr(quoted))
                        .append(" | **").append(formatInr(p.getEffectiveContractAmount())).append("**")
                        .append(" | ").append(formatInr(safeBd(p.getNegotiationReductionAmount()))).append(" |\n");
            }
        }
        out.append("\n");
        return true;
    }

    private boolean handleSdModeAndEmdConversionIntent(StringBuilder out, String q, Set<String> allowed, int limit) {
        boolean askBg = containsAny(q, "bg mm", "margin money", "full bg", "bank guarantee");
        boolean askEmdConv = containsAny(q, "converted into sd", "emd converted", "emd to sd");
        if (!askBg && !askEmdConv) {
            return false;
        }
        if (!canView(allowed, "PROJECTS") && !canView(allowed, "DEPOSITS")) {
            out.append("You do not have permission to view **SD / BG / EMD Conversion** records.\n\n");
            return true;
        }
        if (askBg) {
            List<Project> rows = projectRepository.findBgProjectsBounded(PageRequest.of(0, limit));
            out.append("### Bank Guarantee (BG & BG MM) Security Deposits\n");
            out.append("_Note: For **BG MM**, the Margin Money (MM) FDR is shown separately and is **never** added to the SD total._\n");
            if (rows.isEmpty()) {
                out.append("\nNo projects currently use Bank Guarantee (BG) as SD mode.\n\n");
            } else {
                out.append("\n| Project | BG Type | BG / SD Amt | MM % | MM FDR (Separate) |\n| --- | --- | --- | --- | --- |\n");
                for (Project p : rows) {
                    out.append("| ").append(firstNonBlank(p.getPackageNo(), p.getTenderId(), "-"))
                            .append(" | ").append("BG_MM".equalsIgnoreCase(p.getSdBgType()) ? "BG MM" : "Full BG")
                            .append(" | **").append(formatInr(safeBd(p.getSdBgAmount() != null ? p.getSdBgAmount() : p.getSecurityDepositAmount()))).append("**")
                            .append(" | ").append(p.getSdMmPercent() != null ? p.getSdMmPercent() + "%" : "-")
                            .append(" | ").append(p.getSdMmFdrAmount() != null ? formatInr(p.getSdMmFdrAmount()) : "-").append(" |\n");
                }
                out.append("\n");
            }
        }
        if (askEmdConv) {
            List<Project> rows = projectRepository.findEmdConvertedToSdBounded(PageRequest.of(0, limit));
            out.append("### EMD Converted into Security Deposit\n");
            out.append("_Converted EMDs are excluded from Pending EMD everywhere and counted **once** inside SD._\n");
            if (rows.isEmpty()) {
                out.append("\nNo projects currently have EMD converted into SD.\n\n");
            } else {
                out.append("\n| Project | EMD Amt | Conversion Date | Total SD |\n| --- | --- | --- | --- |\n");
                for (Project p : rows) {
                    out.append("| ").append(firstNonBlank(p.getPackageNo(), p.getTenderId(), "-"))
                            .append(" | ").append(formatInr(safeBd(p.getEmdAmt())))
                            .append(" | ").append(formatDate(p.getEmdConversionDate()))
                            .append(" | **").append(formatInr(safeBd(p.getSecurityDepositAmount()))).append("** |\n");
                }
                out.append("\n");
            }
        }
        return true;
    }

    private BigDecimal asBd(Object val) {
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return BigDecimal.ZERO;
    }

    @Transactional(readOnly = true)
    public String answerBuiltIn(String question, String username, Set<String> allowedViewPages) {
        return answerBuiltIn(question, username, allowedViewPages, ZoneId.systemDefault());
    }

    @Transactional(readOnly = true)
    public String answerBuiltIn(String question, String username, Set<String> allowedViewPages, ZoneId userZone) {
        if (allowedViewPages.isEmpty()) {
            return "You currently do not have **VIEW** permission for any modules. Please contact your Super Administrator.";
        }
        ZoneId zone = userZone != null ? userZone : ZoneId.systemDefault();
        LocalDateTime nowUser = LocalDateTime.now(zone);
        LocalDate today = nowUser.toLocalDate();
        String q = normalizeQuery(question);
        int requestedLimit = extractRequestedLimit(q, DEFAULT_LIST_LIMIT);
        Map<String, String> deptNames = loadDepartmentMapBounded();

        if (isTimeOrDateQuery(q)) {
            return buildCurrentTimeReply(nowUser, zone);
        }
        if (isGreetingOrHelpQuery(q)) {
            return buildHelpMenu(username, allowedViewPages, nowUser, zone);
        }

        // Dynamic SQL-style aggregates (SUM, AVG, MIN, MAX, COUNT, GROUP BY, lakh/crore & date filters) via safe CriteriaBuilder
        String analyticsReply = analyticsQueryService.tryExecuteAnalytics(q, allowedViewPages, zone);
        if (analyticsReply != null) {
            return analyticsReply;
        }

        String specific = trySpecificEntityLookup(q, allowedViewPages, deptNames, today, zone, requestedLimit);
        if (specific != null) {
            return specific;
        }

        if (isRankingQuery(q)) {
            String ranked = tryRankingAnswer(q, allowedViewPages, deptNames, Math.min(requestedLimit, 10));
            if (ranked != null) {
                return ranked;
            }
        }

        StringBuilder out = new StringBuilder();
        boolean matched = appendIntentSections(out, q, username, allowedViewPages, deptNames, today, zone, requestedLimit);
        if (!matched) {
            appendOverviewReadable(out, username, allowedViewPages, deptNames, today, zone, Math.min(requestedLimit, 6));
        }
        return out.toString().trim();
    }

    private boolean appendIntentSections(
            StringBuilder out,
            String q,
            String username,
            Set<String> allowed,
            Map<String, String> deptNames,
            LocalDate today,
            ZoneId zone,
            int limit
    ) {
        boolean matched = false;
        matched |= handleActivityLogIntent(out, q, allowed);
        matched |= handleNegotiationIntent(out, q, allowed, limit);
        matched |= handleSdModeAndEmdConversionIntent(out, q, allowed, limit);
        matched |= handleTenderIntent(out, q, allowed, zone, limit);
        matched |= handleApprovalIntent(out, q, allowed, limit);
        matched |= handleDepositIntent(out, q, allowed, zone, limit);
        matched |= handleRabFdrIntent(out, q, allowed, limit);
        matched |= handleRaBillIntent(out, q, allowed, limit);
        matched |= handleTaskIntent(out, q, username, allowed, today, limit);
        boolean timeLimitMatched = handleTimeLimitIntent(out, q, allowed, today, limit);
        if (!timeLimitMatched || containsAny(q, "project", "projects", "running", "completed", "delayed", "on hold", "not started")) {
            matched |= handleProjectIntent(out, q, allowed, deptNames, today, limit);
        }
        matched |= timeLimitMatched;
        matched |= handleMasterIntent(out, q, allowed, deptNames);
        matched |= handleUserIntent(out, q, allowed);
        matched |= handleErrorLogIntent(out, q, allowed, zone, limit);
        matched |= handleEmailIntent(out, q, allowed, today);
        matched |= handleBackupIntent(out, q, allowed, zone);
        return matched;
    }

    private boolean handleTenderIntent(StringBuilder out, String q, Set<String> allowed, ZoneId zone, int limit) {
        boolean hit = containsAny(q, "tender", "tendr", "award", "not submitted", "unsubmitted",
                "deadline", "submission", "submision", "last date", "emd pending", "notice no")
                || containsAnyWord(q, "bid", "bids", "l-2", "l-3", "l-4", "l2", "l3", "l4");
        if (!hit) return false;
        if (!canView(allowed, "NEW_TENDERS")) appendDenied(out, "New Tender");
        else appendNewTendersReadable(out, q, zone, limit);
        return true;
    }

    private boolean handleApprovalIntent(StringBuilder out, String q, Set<String> allowed, int limit) {
        if (!containsAny(q, "approval", "approvals", "manjuri", "manjoori", "additional", "extra amount", "excess", "total est", "sanction", "revised")) {
            return false;
        }
        if (!canView(allowed, "APPROVALS") && !canView(allowed, "PROJECTS") && !canView(allowed, "DASHBOARD")) {
            appendDenied(out, "Approvals / Manjuri");
        } else {
            appendApprovalsReadable(out, limit);
        }
        return true;
    }

    private boolean handleDepositIntent(StringBuilder out, String q, Set<String> allowed, ZoneId zone, int limit) {
        boolean hit = containsAny(q, "deposit", "depost", "retention", "security deposit", "liability",
                "withheld", "withold", "release date", "released", "refund", "first rm", "last rm", "additional sd")
                || containsAnyWord(q, "sd", "rm", "rm1", "rm2", "dlp", "emd", "alert", "alerts");
        if (!hit) return false;
        if (!canView(allowed, "DEPOSITS")) appendDenied(out, "Deposits");
        else appendDepositsReadable(out, q, zone, limit);
        return true;
    }

    private boolean handleRaBillIntent(StringBuilder out, String q, Set<String> allowed, int limit) {
        boolean hit = containsAny(q, "ra bill", "ra bills", "bill summary", "gross billed", "net payment",
                "cgst", "sgst", "deduction", "invoice", "billed")
                || containsAnyWord(q, "bill", "bills", "ra", "rab", "gross", "net", "payment", "paid", "gst", "tds", "cess");
        if (!hit) return false;
        if (!canView(allowed, "RA_BILLS")) appendDenied(out, "RA Bills");
        else appendRaBillsReadable(out, limit);
        return true;
    }

    private boolean handleTaskIntent(StringBuilder out, String q, String username, Set<String> allowed, LocalDate today, int limit) {
        boolean hit = containsAny(q, "task", "tasks", "todo", "to-do", "to do", "daily task", "pending work", "work pending", "kaam", "baki", "workflow")
                || containsAnyWord(q, "daily");
        if (!hit) return false;
        if (!canView(allowed, "DAILY_TASKS") && !canView(allowed, "DASHBOARD")) appendDenied(out, "Daily Tasks");
        else appendTasksReadable(out, q, username, today, limit);
        return true;
    }

    private boolean handleTimeLimitIntent(StringBuilder out, String q, Set<String> allowed, LocalDate today, int limit) {
        if (!containsAny(q, "time limit", "timelimit", "extension", "extensions", "extended", "expire", "expired", "overdue", "days left", "sub-site", "subsite")) {
            return false;
        }
        if (!canView(allowed, "PROJECTS") && !canView(allowed, "DASHBOARD")) appendDenied(out, "Projects / Time Limits");
        else appendTimeLimitsReadable(out, today, limit);
        return true;
    }

    private boolean handleProjectIntent(StringBuilder out, String q, Set<String> allowed, Map<String, String> deptNames, LocalDate today, int limit) {
        boolean hit = containsAny(q, "project", "projects", "work order", "contract", "running", "completed",
                "delayed", "on hold", "not started", "school", "village", "district", "taluka")
                || containsAnyWord(q, "proj", "prj", "site", "sites", "wo", "status");
        if (!hit) return false;
        if (!canView(allowed, "PROJECTS") && !canView(allowed, "DASHBOARD")) appendDenied(out, "Projects");
        else appendProjectsReadable(out, q, deptNames, today, limit);
        return true;
    }

    private boolean handleMasterIntent(StringBuilder out, String q, Set<String> allowed, Map<String, String> deptNames) {
        boolean hit = containsAny(q, "master data", "department", "departments", "ref person", "reference person", "related to")
                || containsAnyWord(q, "master", "dept");
        if (!hit) return false;
        if (!canView(allowed, "MASTER_DATA") && !canView(allowed, "PROJECTS")) appendDenied(out, "Master Data");
        else appendMasterDataReadable(out, deptNames);
        return true;
    }

    private boolean handleUserIntent(StringBuilder out, String q, Set<String> allowed) {
        boolean hit = containsAny(q, "user management", "active users", "permission")
                || containsAnyWord(q, "user", "users", "team", "role", "roles", "admin", "staff", "member", "members");
        if (!hit) return false;
        if (!canView(allowed, "USER_MANAGEMENT")) appendDenied(out, "User Management");
        else appendUsersReadable(out);
        return true;
    }

    private boolean handleErrorLogIntent(StringBuilder out, String q, Set<String> allowed, ZoneId zone, int limit) {
        boolean hit = containsAny(q, "error log", "error logs", "exception", "crash")
                || containsAnyWord(q, "error", "errors", "log", "logs", "bug", "bugs", "500", "401", "403", "404");
        if (!hit) return false;
        if (!canView(allowed, "ERROR_LOGS")) appendDenied(out, "System Error Logs");
        else appendErrorLogsReadable(out, zone, limit);
        return true;
    }

    private boolean handleEmailIntent(StringBuilder out, String q, Set<String> allowed, LocalDate today) {
        boolean hit = containsAny(q, "email log", "email template", "templates")
                || containsAnyWord(q, "email", "emails", "mail", "otp", "2fa", "smtp", "template");
        if (!hit) return false;
        if (!canView(allowed, "EMAIL_SETTINGS")) appendDenied(out, "Email & 2FA");
        else appendEmailReadable(out, today);
        return true;
    }

    private boolean handleBackupIntent(StringBuilder out, String q, Set<String> allowed, ZoneId zone) {
        boolean hit = containsAny(q, "backup", "restore", "scheduler", "cron")
                || containsAnyWord(q, "sql", "s3");
        if (!hit) return false;
        if (!canView(allowed, "DB_BACKUP")) appendDenied(out, "Database Backup");
        else appendBackupReadable(out, zone);
        return true;
    }

    private void appendDenied(StringBuilder out, String module) {
        out.append("You do not have **VIEW** permission to access **").append(module).append("** data.\n\n");
    }

    private String buildCurrentTimeReply(LocalDateTime nowUser, ZoneId zone) {
        return "### Current Date & Time\n"
                + "| Field | Value |\n| --- | --- |\n"
                + "| Date | **" + nowUser.format(DATE_FMT) + "** |\n"
                + "| Time | **" + nowUser.format(TIME_FMT) + "** |\n"
                + "| Timezone | **" + formatZoneLabel(zone) + "** |\n\n"
                + "All deadlines, overdue counts, and timestamps shown in this chat automatically use your system timezone.";
    }

    private String buildHelpMenu(String username, Set<String> allowed, LocalDateTime nowUser, ZoneId zone) {
        StringBuilder out = new StringBuilder();
        out.append("Hello **").append(username).append("**! I run **DB-level indexed queries** (OOM-safe for millions of rows) on your live **KRS Construction** database (`")
                .append(nowUser.format(DT_FMT)).append(" · ").append(zone.getId()).append("`).\n\n");
        out.append("Try asking:\n");
        if (canView(allowed, "PROJECTS") || canView(allowed, "DASHBOARD")) {
            out.append("• **Projects** — `Latest 2 projects`, `Show running projects`, `Project 139541`, `Vadodara project`, `Top 3 projects`\n");
        }
        if (canView(allowed, "APPROVALS")) {
            out.append("• **Approvals / Manjuri** — `Additional amounts and Total EST`, `Latest 3 approvals`\n");
        }
        if (canView(allowed, "NEW_TENDERS")) {
            out.append("• **New Tenders** — `Upcoming tender deadlines`, `Not submitted tenders`, `Award percentage`, `Not awarded EMD pending`\n");
        }
        if (canView(allowed, "RA_BILLS")) {
            out.append("• **RA Bills** — `RA bills summary`, `Latest 2 bills`, `Highest 3 bills`\n");
        }
        if (canView(allowed, "DEPOSITS")) {
            out.append("• **Deposits & DLP** — `SD / RM liability alerts`, `Pending deposits`, `Withheld status`, `First RM`\n");
        }
        if (canView(allowed, "DAILY_TASKS") || canView(allowed, "DASHBOARD")) {
            out.append("• **Tasks** — `Pending tasks for today`, `Overdue tasks`, `Count tasks by priority`\n");
        }
        out.append("\n**SQL-Style Queries (`CriteriaBuilder`, zero raw SQL, OOM-safe):**\n");
        out.append("• Aggregates: `SUM, AVG, MIN, MAX RA bills` · `AVG contract of running projects`\n");
        out.append("• Filters & BETWEEN: `RA bills between 10 lakh and 1 crore` · `Projects in 2026`\n");
        out.append("• Sort / Limit / Offset: `RA bills order by amount desc limit 3 offset 2` · `page 2`\n");
        out.append("• Group / Distinct: `Deposits grouped by status` · `DISTINCT departments in projects`\n");
        return out.toString().trim();
    }

    private String trySpecificEntityLookup(
            String q,
            Set<String> allowed,
            Map<String, String> deptNames,
            LocalDate today,
            ZoneId zone,
            int limit
    ) {
        if (q.length() < 3) return null;
        List<String> distinctive = extractKeywords(q).stream()
                .filter(kw -> kw.length() >= 3 && !GENERIC_MODULE_WORDS.contains(kw)
                        && !kw.equals("date") && !kw.equals("closed") && !kw.equals("close")
                        && !kw.equals("updated") && !kw.equals("days") && !kw.equals("sort")
                        && !kw.equals("order") && !kw.equals("summary") && !kw.equals("alerts"))
                .toList();
        if (distinctive.isEmpty()) return null;

        int bounded = Math.min(Math.max(limit, 1), 6);
        boolean wantsRaBill = containsAny(q, "ra bill", "ra bills") || containsAnyWord(q, "bill", "bills", "rab");
        boolean wantsDeposit = containsAny(q, "deposit", "deposits", "withheld") || containsAnyWord(q, "sd", "rm", "emd");
        boolean wantsTender = containsAny(q, "new tender", "new tenders") || containsAnyWord(q, "tender", "tenders");

        // 1. Explicit RA Bill cross-column search (e.g. "patan girls hostel ra bill")
        if (wantsRaBill && canView(allowed, "RA_BILLS")) {
            List<RaBill> matchedBills = smartSearchService.searchRaBillsMultiWord(distinctive, bounded);
            if (!matchedBills.isEmpty()) {
                return buildRaBillTable("Matching RA Bills (" + String.join(" ", distinctive) + ")", matchedBills);
            }
        }

        // 2. Explicit Deposit cross-column search (e.g. "patan girls hostel deposit")
        if (wantsDeposit && canView(allowed, "DEPOSITS") && !containsAny(q, "withheld balance")) {
            List<ProjectDeposit> matchedDeps = smartSearchService.searchDepositsMultiWord(distinctive, bounded);
            if (!matchedDeps.isEmpty()) {
                StringBuilder out = new StringBuilder("### Matching Deposits (" + String.join(" ", distinctive) + ")\n");
                appendDepositRowsTable(out, matchedDeps, "Results");
                return out.toString().trim();
            }
        }

        // 3. Project multi-word cross-column search (e.g. "patan girls hostol project details show")
        if ((canView(allowed, "PROJECTS") || canView(allowed, "DASHBOARD"))
                && !containsAny(q, "highest", "lowest", "largest", "smallest", "summary", "overview")) {
            List<Project> matchedProjects = smartSearchService.searchProjectsMultiWord(distinctive, deptNames, Math.min(bounded, 4));
            if (!matchedProjects.isEmpty()) {
                Map<Long, BigDecimal> addlMap = loadApprovalSumsForProjects(matchedProjects);
                return buildProjectDeepDetails(matchedProjects, allowed, deptNames, addlMap, today);
            }
        }

        // 4. New Tender multi-word cross-column search
        if ((wantsTender || canView(allowed, "NEW_TENDERS")) && canView(allowed, "NEW_TENDERS")
                && !containsAny(q, "deadline", "not submitted", "not awarded", "award", "summary", "overview")) {
            List<NewTender> matchedTenders = smartSearchService.searchNewTendersMultiWord(distinctive, deptNames, bounded);
            if (!matchedTenders.isEmpty()) {
                return buildTenderDeepDetails(matchedTenders, deptNames, zone);
            }
        }

        // 5. Fallback RA Bill search when user typed only a bill number/agency name
        if (canView(allowed, "RA_BILLS")) {
            List<RaBill> matchedBills = smartSearchService.searchRaBillsMultiWord(distinctive, bounded);
            if (!matchedBills.isEmpty()) {
                return buildRaBillTable("Matching RA Bills", matchedBills);
            }
        }
        return null;
    }

    private String buildProjectDeepDetails(
            List<Project> matches,
            Set<String> allowed,
            Map<String, String> deptNames,
            Map<Long, BigDecimal> approvalsByProject,
            LocalDate today
    ) {
        StringBuilder out = new StringBuilder();
        for (Project p : matches) {
            appendSingleProjectDetail(out, p, allowed, deptNames, approvalsByProject, today);
        }
        return out.toString().trim();
    }

    private void appendSingleProjectDetail(
            StringBuilder out,
            Project p,
            Set<String> allowed,
            Map<String, String> deptNames,
            Map<Long, BigDecimal> approvalsByProject,
            LocalDate today
    ) {
        String title = nonBlank(p.getPackageNo()) ? p.getPackageNo() : orDash(p.getTenderId());
        BigDecimal baseCost = projectCost(p);
        BigDecimal additional = approvalsByProject.getOrDefault(p.getId(), BigDecimal.ZERO);
        long docCount = documentRepository.countByProjectIdAndIsActiveTrue(p.getId());
        LocalDate liabilityEnd = computeLiabilityEnd(p);

        out.append("### Project Details — ").append(title);
        if (nonBlank(p.getTenderId()) && !title.equals(p.getTenderId())) {
            out.append(" (#").append(p.getTenderId()).append(")");
        }
        out.append("\n| Field | Value |\n| --- | --- |\n");
        out.append("| Name of Work | ").append(safePipe(clampText(p.getNameOfWork(), 110))).append(" |\n");
        out.append("| Department | ").append(safePipe(resolveDept(p.getDepartmentName(), deptNames))).append(" |\n");
        out.append("| Work Order No | ").append(safePipe(orDash(p.getWorkOrderNumber()))).append(" |\n");
        out.append("| Status | **").append(safePipe(orDash(p.getStatus()))).append("** |\n");
        out.append("| Tendered / Contract Cost | **").append(formatInr(baseCost)).append("** |\n");
        out.append("| Additional Approvals / Manjuri | **").append(formatInr(additional)).append("** |\n");
        out.append("| Total EST Amount | **").append(formatInr(baseCost.add(additional))).append("** |\n");
        out.append("| Sub-sites Completed | ").append(orZero(p.getCompletedSitesCount())).append(" / ").append(orZero(p.getTotalSitesCount())).append(" |\n");
        out.append("| Work Order / Completion | ").append(formatDate(p.getWorkOrderDate())).append(" → ").append(formatDate(p.getCompletionDateActual())).append(" |\n");
        out.append("| DLP / Liability End Date | ").append(formatDlpSummary(p, liabilityEnd)).append(" |\n");
        out.append("| Ref Person / Documents | ").append(safePipe(orDash(p.getRefPerson()))).append(" · ").append(docCount).append(" doc(s) |\n");

        appendProjectBillsSection(out, p.getId(), allowed);
        appendProjectDepositsSection(out, p.getId(), allowed);
        appendProjectLocationsSection(out, p, today);
        out.append("\n");
    }

    private String formatDlpSummary(Project p, LocalDate liabilityEnd) {
        String months = p.getEffectiveDlpMonths() != null ? p.getEffectiveDlpMonths() + " months" : "-";
        return months + " → " + formatDate(liabilityEnd);
    }

    private void appendProjectBillsSection(StringBuilder out, Long projectId, Set<String> allowed) {
        if (!canView(allowed, "RA_BILLS")) return;
        Object[] stats = unwrapSingleRow(raBillRepository.summarizeProjectBills(projectId));
        long count = toLong(stats, 0);
        if (count == 0) {
            out.append("\n**RA Bills:** None recorded yet.\n");
            return;
        }
        BigDecimal gross = toBd(stats, 1);
        List<RaBill> pBills = raBillRepository.findProjectBillsBounded(projectId, PageRequest.of(0, 6));
        out.append("\n**RA Bills (").append(count).append(" · Gross ").append(formatInr(gross)).append("):**\n");
        out.append("| Bill | Gross | Net Payment | Date |\n| --- | --- | --- | --- |\n");
        pBills.forEach(b -> out.append("| ").append(safePipe(orDash(b.getRaBillNumber())))
                .append(" | ").append(formatInr(billGross(b)))
                .append(" | **").append(formatInr(b.getNetPayment())).append("**")
                .append(" | ").append(formatDate(b.getDateOfBill())).append(" |\n"));
    }

    private void appendProjectDepositsSection(StringBuilder out, Long projectId, Set<String> allowed) {
        if (!canView(allowed, "DEPOSITS")) return;
        List<ProjectDeposit> pDeps = depositRepository.findPositiveByProjectIdBounded(projectId, PageRequest.of(0, 12));
        if (pDeps.isEmpty()) return;
        out.append("\n**Active Deposits (> ₹0):**\n");
        out.append("| Type | Amount | Status | Release Date |\n| --- | --- | --- | --- |\n");
        pDeps.forEach(d -> out.append("| ").append(safePipe(orDash(d.getDepositType())))
                .append(" | **").append(formatInr(d.getAmount())).append("**")
                .append(" | ").append(safePipe(orDash(d.getStatus())))
                .append(" | ").append(formatDate(d.getReleaseDate())).append(" |\n"));
    }

    private void appendProjectLocationsSection(StringBuilder out, Project p, LocalDate today) {
        if (p.getLocations() == null || p.getLocations().isEmpty()) return;
        out.append("\n**Sub-sites (").append(p.getLocations().size()).append("):**\n");
        p.getLocations().stream().limit(8).forEach(loc -> {
            String name = firstNonBlank(loc.getSchoolName(), loc.getVillageName(), loc.getDistrict(), "Sub-site");
            String state = Boolean.TRUE.equals(loc.getIsCompleted()) ? "Completed" : "Running";
            out.append("• **").append(safePipe(name)).append("** — ").append(state);
            if (loc.getClosedDate() != null && !Boolean.TRUE.equals(loc.getIsCompleted())) {
                long days = ChronoUnit.DAYS.between(today, loc.getClosedDate());
                out.append(" (Due `").append(formatDate(loc.getClosedDate())).append("`, ").append(formatDaysDelta(days)).append(")");
            }
            out.append("\n");
        });
    }

    private String buildTenderDeepDetails(List<NewTender> matches, Map<String, String> deptNames, ZoneId zone) {
        StringBuilder out = new StringBuilder("### Matching New Tenders\n");
        out.append("| Tender ID | Pkg / Notice | Department | Submission | Result | EMD |\n");
        out.append("| --- | --- | --- | --- | --- | --- |\n");
        for (NewTender t : matches) {
            String pkg = firstNonBlank(t.getPackageNo(), t.getNoticeNo(), "-");
            String sub = orDash(t.getSubmissionStatus());
            if (t.getLastSubmissionDatetime() != null && !"Submitted".equalsIgnoreCase(t.getSubmissionStatus())) {
                sub = sub + " (Due " + t.getLastSubmissionDatetime().format(DT_FMT) + ")";
            }
            String result = orDash(t.getTenderResult());
            if (nonBlank(t.getOurPosition())) {
                result = result + " (" + t.getOurPosition() + ")";
            }
            out.append("| **").append(safePipe(orDash(t.getTenderId()))).append("**")
                    .append(" | ").append(safePipe(pkg))
                    .append(" | ").append(safePipe(clampText(resolveDept(t.getDepartmentName(), deptNames), 28)))
                    .append(" | ").append(safePipe(sub))
                    .append(" | ").append(safePipe(result))
                    .append(" | ").append(formatInr(t.getEmdAmt())).append(" (").append(orDash(t.getEmdStatus())).append(") |\n");
        }
        out.append("\n_Timezone: ").append(zone.getId()).append("_");
        return out.toString().trim();
    }

    private String tryRankingAnswer(String q, Set<String> allowed, Map<String, String> deptNames, int limit) {
        boolean lowest = containsAny(q, "lowest", "smallest", "minimum", "least") || containsWord(q, "min");
        PageRequest page = PageRequest.of(0, limit);

        if ((containsAnyWord(q, "bill", "bills", "rab", "payment") || containsAny(q, "ra bill")) && canView(allowed, "RA_BILLS")) {
            List<RaBill> sorted = lowest
                    ? raBillRepository.findTopBillsByGrossAsc(page)
                    : raBillRepository.findTopBillsByGrossDesc(page);
            return buildRaBillTable((lowest ? "Lowest " : "Highest ") + sorted.size() + " RA Bills", sorted);
        }
        if ((containsAny(q, "tender") || containsWord(q, "emd")) && canView(allowed, "NEW_TENDERS")) {
            List<NewTender> sorted = lowest
                    ? newTenderRepository.findVisibleByEmdAsc(page)
                    : newTenderRepository.findVisibleByEmdDesc(page);
            StringBuilder out = new StringBuilder("### " + (lowest ? "Lowest " : "Highest ") + sorted.size() + " EMD Tenders\n");
            out.append("| Tender ID | Pkg / Notice | EMD | Status |\n| --- | --- | --- | --- |\n");
            for (NewTender t : sorted) {
                out.append("| **").append(safePipe(orDash(t.getTenderId()))).append("** | ")
                        .append(safePipe(firstNonBlank(t.getPackageNo(), t.getNoticeNo(), "-"))).append(" | ")
                        .append(formatInr(t.getEmdAmt())).append(" | ")
                        .append(safePipe(orDash(t.getEmdStatus()))).append(" |\n");
            }
            return out.toString().trim();
        }
        if (canView(allowed, "PROJECTS") || canView(allowed, "DASHBOARD")) {
            List<Project> sorted = lowest
                    ? projectRepository.findTopActiveProjectsByCostAsc(page)
                    : projectRepository.findTopActiveProjectsByCostDesc(page);
            Map<Long, BigDecimal> addlMap = loadApprovalSumsForProjects(sorted);
            StringBuilder out = new StringBuilder("### " + (lowest ? "Lowest " : "Highest ") + sorted.size() + " Value Projects\n");
            out.append("| Package / Tender | Department | Contract | Additional | Total EST | Status |\n| --- | --- | --- | --- | --- | --- |\n");
            for (Project p : sorted) {
                BigDecimal base = projectCost(p);
                BigDecimal add = addlMap.getOrDefault(p.getId(), BigDecimal.ZERO);
                out.append("| **").append(safePipe(firstNonBlank(p.getPackageNo(), p.getTenderId(), "-"))).append("** | ")
                        .append(safePipe(clampText(resolveDept(p.getDepartmentName(), deptNames), 26))).append(" | ")
                        .append(formatInr(base)).append(" | ")
                        .append(formatInr(add)).append(" | **")
                        .append(formatInr(base.add(add))).append("** | ")
                        .append(safePipe(orDash(p.getStatus()))).append(" |\n");
            }
            return out.toString().trim();
        }
        return null;
    }

    private void appendOverviewReadable(
            StringBuilder out,
            String username,
            Set<String> allowed,
            Map<String, String> deptNames,
            LocalDate today,
            ZoneId zone,
            int limit
    ) {
        out.append("Hello **").append(username).append("**! Here is your live **KRS Construction** snapshot (`")
                .append(LocalDateTime.now(zone).format(DT_FMT)).append(" · ").append(zone.getId()).append("`):\n\n");
        if (canView(allowed, "PROJECTS") || canView(allowed, "DASHBOARD")) {
            appendProjectsReadable(out, "", deptNames, today, limit);
            out.append("\n");
        }
        if (canView(allowed, "NEW_TENDERS")) {
            appendNewTendersReadable(out, "", zone, limit);
            out.append("\n");
        }
        if (canView(allowed, "DEPOSITS")) {
            appendDepositsReadable(out, "", zone, limit);
            out.append("\n");
        }
        if (canView(allowed, "RA_BILLS")) {
            appendRaBillsReadable(out, limit);
            out.append("\n");
        }
        if (canView(allowed, "DAILY_TASKS") || canView(allowed, "DASHBOARD")) {
            appendTasksReadable(out, "", username, today, limit);
        }
    }

    private void appendProjectsSummary(StringBuilder sb, Map<String, String> deptNames, LocalDate today) {
        Object[] pStats = unwrapSingleRow(projectRepository.summarizeActiveProjects());
        Object[] aStats = unwrapSingleRow(approvalRepository.summarizeApprovals());
        long totalActive = toLong(pStats, 0);
        long running = toLong(pStats, 1);
        long completed = toLong(pStats, 2);
        BigDecimal totalContract = toBd(pStats, 3);
        BigDecimal totalAdditional = toBd(aStats, 1);

        List<Project> recent = projectRepository.findRecentActiveProjects(PageRequest.of(0, 25));
        Map<Long, BigDecimal> addlMap = loadApprovalSumsForProjects(recent);

        sb.append("=== PROJECTS ===\n");
        sb.append("Total Active: ").append(totalActive)
                .append(" | Running: ").append(running)
                .append(" | Completed: ").append(completed)
                .append(" | Total Contract: ").append(formatInr(totalContract))
                .append(" | Total Approvals/Additional: ").append(formatInr(totalAdditional))
                .append(" | Total EST: ").append(formatInr(totalContract.add(totalAdditional))).append("\n");
        recent.forEach(p -> appendProjectContextRow(sb, p, deptNames, addlMap));

        List<String> lines = buildSubSiteAlertLinesBounded(today, 12);
        if (!lines.isEmpty()) {
            sb.append("Time Limit Alerts (<=120d or Expired, excluding completed):\n");
            lines.forEach(l -> sb.append("- ").append(l).append("\n"));
        }
        sb.append("\n");
    }

    private void appendProjectContextRow(StringBuilder sb, Project p, Map<String, String> deptNames, Map<Long, BigDecimal> addlMap) {
        BigDecimal cost = projectCost(p);
        BigDecimal add = addlMap.getOrDefault(p.getId(), BigDecimal.ZERO);
        sb.append("- Project #").append(p.getId())
                .append(" | Pkg: ").append(orDash(p.getPackageNo()))
                .append(" | TenderID: ").append(orDash(p.getTenderId()))
                .append(" | WO: ").append(orDash(p.getWorkOrderNumber()))
                .append(" | Dept: ").append(resolveDept(p.getDepartmentName(), deptNames))
                .append(" | Work: ").append(clampText(p.getNameOfWork(), 85))
                .append(" | Ref: ").append(orDash(p.getRefPerson()))
                .append(" | Status: ").append(orDash(p.getStatus()))
                .append(" | Cost: ").append(formatInr(cost))
                .append(" | Addl: ").append(formatInr(add))
                .append(" | TotalEST: ").append(formatInr(cost.add(add)))
                .append(" | Completion: ").append(formatDate(p.getCompletionDateActual()))
                .append(" | DLP: ").append(p.getEffectiveDlpMonths() != null ? p.getEffectiveDlpMonths() + "m" : "-")
                .append(" | LiabilityEnd: ").append(formatDate(computeLiabilityEnd(p)))
                .append(" | Sites: ").append(orZero(p.getCompletedSitesCount())).append("/").append(orZero(p.getTotalSitesCount()))
                .append("\n");
    }

    private void appendProjectsReadable(StringBuilder out, String q, Map<String, String> deptNames, LocalDate today, int limit) {
        Object[] pStats = unwrapSingleRow(projectRepository.summarizeActiveProjects());
        Object[] aStats = unwrapSingleRow(approvalRepository.summarizeApprovals());
        long total = toLong(pStats, 0);
        long running = toLong(pStats, 1);
        long completed = toLong(pStats, 2);
        BigDecimal totalContract = toBd(pStats, 3);
        BigDecimal totalAddl = toBd(aStats, 1);

        String filter = detectProjectStatusFilter(q);
        String mode = resolveProjectMode(filter);
        String statusLike = "CONTAINS".equals(mode) ? filter : null;
        List<Project> rows = projectRepository.findActiveProjectsByMode(mode, statusLike, PageRequest.of(0, limit));
        Map<Long, BigDecimal> addlMap = loadApprovalSumsForProjects(rows);

        String heading = filter.isEmpty() ? "Projects" : filter + " Projects";
        out.append("### ").append(heading).append(" (").append(total).append(" Total · ")
                .append(running).append(" Running · ").append(completed).append(" Completed)\n");
        out.append("Contract Value: **").append(formatInr(totalContract)).append("** · Additional Approvals: **")
                .append(formatInr(totalAddl)).append("** · Total EST: **")
                .append(formatInr(totalContract.add(totalAddl))).append("**\n");
        if (!rows.isEmpty()) {
            out.append("| Package / Tender | Department | Status | Total EST | Sites |\n");
            out.append("| --- | --- | --- | --- | --- |\n");
            rows.forEach(p -> {
                BigDecimal est = projectCost(p).add(addlMap.getOrDefault(p.getId(), BigDecimal.ZERO));
                String sites = orZero(p.getCompletedSitesCount()) + "/" + orZero(p.getTotalSitesCount());
                out.append("| ").append(safePipe(firstNonBlank(p.getPackageNo(), p.getTenderId(), "-")))
                        .append(" | ").append(safePipe(clampText(resolveDept(p.getDepartmentName(), deptNames), 30)))
                        .append(" | ").append(safePipe(orDash(p.getStatus())))
                        .append(" | **").append(formatInr(est)).append("**")
                        .append(" | ").append(sites).append(" |\n");
            });
            out.append("\n_Showing latest ").append(rows.size()).append(" matching record(s) via indexed LIMIT query._\n");
        }
        if (!"Completed".equals(filter)) {
            List<String> urgentSites = buildSubSiteAlertLinesBounded(today, 5);
            if (!urgentSites.isEmpty()) {
                out.append("\n**Urgent Time Limits:**\n");
                urgentSites.forEach(line -> out.append("• ").append(line).append("\n"));
            }
        }
    }

    private String resolveProjectMode(String filter) {
        if ("Running".equals(filter)) return "RUNNING";
        if ("Completed".equals(filter)) return "COMPLETED";
        if (!filter.isEmpty()) return "CONTAINS";
        return "ALL";
    }

    private String detectProjectStatusFilter(String q) {
        boolean hasRunning = containsAny(q, "running", "active", "ongoing");
        boolean hasCompleted = containsAny(q, "completed", "complete");
        if (hasRunning && !hasCompleted) return "Running";
        if (hasCompleted && !hasRunning) return "Completed";
        if (containsAny(q, "delayed")) return "Delayed";
        if (containsAny(q, "on hold") || containsWord(q, "hold")) return "Hold";
        if (containsAny(q, "not started")) return "Not Started";
        return "";
    }

    private void appendTimeLimitsReadable(StringBuilder out, LocalDate today, int limit) {
        List<String> lines = buildSubSiteAlertLinesBounded(today, limit);
        out.append("### Time Limit Alerts — Sub-sites & Projects (").append(lines.size()).append(")\n");
        if (lines.isEmpty()) {
            out.append("No running sub-sites or projects are expiring within the next 120 days or overdue.\n");
            return;
        }
        lines.forEach(l -> out.append("• ").append(l).append("\n"));
    }

    private List<String> buildSubSiteAlertLinesBounded(LocalDate today, int limit) {
        LocalDate cutoff = today.plusDays(120);
        int cap = Math.min(Math.max(limit, 1), 25);
        List<Map.Entry<Long, String>> entries = new ArrayList<>();

        List<ProjectLocation> locs = projectRepository.findOpenSubSiteAlertsBounded(cutoff, PageRequest.of(0, cap));
        for (ProjectLocation loc : locs) {
            Project p = loc.getProject();
            LocalDate due = laterDate(loc.getClosedDate(), laterDate(p.getCompletionDateExtended(), p.getTimeLimitExtension()));
            if (due == null) continue;
            long daysLeft = ChronoUnit.DAYS.between(today, due);
            String proj = firstNonBlank(p.getPackageNo(), p.getTenderId(), "Project #" + p.getId());
            String site = firstNonBlank(loc.getSchoolName(), loc.getVillageName(), loc.getDistrict(), "Sub-site");
            entries.add(Map.entry(daysLeft, "**" + safePipe(proj) + "** — " + safePipe(site)
                    + " · Due `" + formatDate(due) + "` · **" + formatDaysDelta(daysLeft) + "**"));
        }

        List<Project> fallbackProjects = projectRepository.findOpenProjectLevelAlertsBounded(cutoff, PageRequest.of(0, cap));
        for (Project p : fallbackProjects) {
            LocalDate ext = laterDate(p.getCompletionDateExtended(), p.getTimeLimitExtension());
            if (ext == null) continue;
            long daysLeft = ChronoUnit.DAYS.between(today, ext);
            String proj = firstNonBlank(p.getPackageNo(), p.getTenderId(), "Project #" + p.getId());
            entries.add(Map.entry(daysLeft, "**" + safePipe(proj) + "** (Project Level) · Due `" + formatDate(ext)
                    + "` · **" + formatDaysDelta(daysLeft) + "**"));
        }

        entries.sort(Comparator.comparingLong(Map.Entry::getKey));
        return entries.stream().limit(cap).map(Map.Entry::getValue).toList();
    }

    private void appendApprovalsSummary(StringBuilder sb) {
        Object[] aStats = unwrapSingleRow(approvalRepository.summarizeApprovals());
        List<Approval> recent = approvalRepository.findRecentApprovals(PageRequest.of(0, 15));
        sb.append("=== APPROVALS / MANJURI ===\n");
        sb.append("Total Entries: ").append(toLong(aStats, 0))
                .append(" | Total Additional Amount: ").append(formatInr(toBd(aStats, 1))).append("\n");
        recent.forEach(a -> sb.append("- ").append(orDash(a.getApprovalType()))
                .append(" | Project: ").append(a.getProject() != null ? firstNonBlank(a.getProject().getPackageNo(), a.getProject().getTenderId(), "-") : "-")
                .append(" | Amount: ").append(formatInr(a.getAmount()))
                .append(" | ExtDate: ").append(formatDate(a.getTimeLimitExtensionDate()))
                .append(" | Status: ").append(orDash(a.getStatus())).append("\n"));
        sb.append("\n");
    }

    private void appendApprovalsReadable(StringBuilder out, int limit) {
        Object[] aStats = unwrapSingleRow(approvalRepository.summarizeApprovals());
        Object[] pStats = unwrapSingleRow(projectRepository.summarizeActiveProjects());
        long count = toLong(aStats, 0);
        BigDecimal totalAddl = toBd(aStats, 1);
        BigDecimal totalContract = toBd(pStats, 3);
        List<Approval> rows = approvalRepository.findRecentApprovals(PageRequest.of(0, limit));

        out.append("### Approvals / Manjuri (").append(count).append(" Total Entries)\n");
        out.append("| Metric | Amount |\n| --- | --- |\n");
        out.append("| Total Contract Value | **").append(formatInr(totalContract)).append("** |\n");
        out.append("| Total Additional / Manjuri | **").append(formatInr(totalAddl)).append("** |\n");
        out.append("| Total EST Amount | **").append(formatInr(totalContract.add(totalAddl))).append("** |\n");
        if (!rows.isEmpty()) {
            out.append("\n| Project | Type | Amount | Date | Extension |\n| --- | --- | --- | --- | --- |\n");
            rows.forEach(a -> {
                String proj = a.getProject() != null ? firstNonBlank(a.getProject().getPackageNo(), a.getProject().getTenderId(), "-") : "-";
                out.append("| ").append(safePipe(proj))
                        .append(" | ").append(safePipe(orDash(a.getApprovalType())))
                        .append(" | **").append(formatInr(a.getAmount())).append("**")
                        .append(" | ").append(formatDate(a.getApprovalDate()))
                        .append(" | ").append(formatDate(a.getTimeLimitExtensionDate())).append(" |\n");
            });
        }
    }

    private void appendNewTendersSummary(StringBuilder sb, Map<String, String> deptNames, ZoneId zone) {
        Object[] stats = unwrapSingleRow(newTenderRepository.summarizeNewTenders());
        long submitted = toLong(stats, 0);
        long awarded = toLong(stats, 1);
        long notAwarded = toLong(stats, 2);
        long notSubmitted = toLong(stats, 3);
        long emdPendingCount = toLong(stats, 4);
        BigDecimal emdPendingTotal = toBd(stats, 5);
        double awardPct = submitted > 0 ? (awarded * 100.0) / submitted : 0.0;

        sb.append("=== NEW TENDERS ===\n");
        sb.append("Submitted: ").append(submitted)
                .append(" | Awarded: ").append(awarded)
                .append(" | Not Awarded: ").append(notAwarded)
                .append(" | Award %: ").append(String.format(Locale.ENGLISH, "%.2f%%", awardPct))
                .append(" | Not Submitted: ").append(notSubmitted)
                .append(" | Not Awarded EMD Pending: ").append(emdPendingCount)
                .append(" (").append(formatInr(emdPendingTotal)).append(")\n");

        newTenderRepository.findVisibleTendersBounded(PageRequest.of(0, 20)).forEach(t ->
                sb.append("- TenderID: ").append(orDash(t.getTenderId()))
                        .append(" | Pkg: ").append(orDash(t.getPackageNo()))
                        .append(" | Notice: ").append(orDash(t.getNoticeNo()))
                        .append(" | Dept: ").append(resolveDept(t.getDepartmentName(), deptNames))
                        .append(" | SubStatus: ").append(orDash(t.getSubmissionStatus()))
                        .append(" | LastDate: ").append(t.getLastSubmissionDatetime() != null ? t.getLastSubmissionDatetime().format(DT_FMT) : "-")
                        .append(" | Result: ").append(orDash(t.getTenderResult()))
                        .append(" | Pos: ").append(orDash(t.getOurPosition()))
                        .append(" | EMD: ").append(formatInr(t.getEmdAmt())).append(" (").append(orDash(t.getEmdStatus())).append(")\n"));

        newTenderService.getSubmissionRemindersBounded(zone, 15).forEach(r ->
                sb.append("- Deadline Alert (").append(zone.getId()).append("): TenderID=").append(orDash(str(r.get("tenderId"))))
                        .append(" | Pkg=").append(orDash(str(r.get("packageOrNotice"))))
                        .append(" | LastDate=").append(formatAnyDateTime(r.get("lastSubmissionDatetime")))
                        .append(" | Level=").append(orDash(str(r.get("level"))))
                        .append(" | TimeLeft=").append(orDash(str(r.get("timeLeftText")))).append("\n"));
        sb.append("\n");
    }

    private void appendNewTendersReadable(StringBuilder out, String q, ZoneId zone, int limit) {
        Object[] stats = unwrapSingleRow(newTenderRepository.summarizeNewTenders());
        long submitted = toLong(stats, 0);
        long awarded = toLong(stats, 1);
        long notAwarded = toLong(stats, 2);
        long notSubmitted = toLong(stats, 3);
        long emdPendingCount = toLong(stats, 4);
        BigDecimal emdPendingTotal = toBd(stats, 5);
        double awardPct = submitted > 0 ? (awarded * 100.0) / submitted : 0.0;

        if (containsAny(q, "not submitted", "unsubmitted") && !containsAny(q, "summary", "pipeline", "all")) {
            List<Map<String, Object>> reminders = newTenderService.getSubmissionRemindersBounded(zone, limit);
            out.append("### Not Submitted Tenders (").append(notSubmitted).append(")\n");
            if (reminders.isEmpty()) {
                out.append("All tenders are submitted! ✅\n");
            } else {
                reminders.forEach(r -> out.append("• Tender ID: **").append(orDash(str(r.get("tenderId")))).append("** | Pkg: ")
                        .append(orDash(str(r.get("packageOrNotice")))).append(" — Due `")
                        .append(formatAnyDateTime(r.get("lastSubmissionDatetime"))).append("` · **")
                        .append(orDash(str(r.get("timeLeftText")))).append("**\n"));
            }
            return;
        }
        if (containsAny(q, "emd pending", "not awarded") && !containsAny(q, "summary", "pipeline", "all")) {
            out.append("### Not Awarded · Pending EMD (").append(emdPendingCount).append(" · **").append(formatInr(emdPendingTotal)).append("**)\n");
            if (emdPendingCount == 0) {
                out.append("No Not Awarded tenders with pending EMD. ✅\n");
            } else {
                List<NewTender> list = newTenderRepository.findNotAwardedEmdPendingBounded(PageRequest.of(0, limit));
                list.forEach(t -> out.append("• Tender ID: **").append(orDash(t.getTenderId())).append("** — EMD **")
                        .append(formatInr(t.getEmdAmt())).append("** (Position: ").append(orDash(t.getOurPosition())).append(")\n"));
            }
            return;
        }

        out.append("### New Tender Pipeline\n");
        out.append("| Metric | Value |\n| --- | --- |\n");
        out.append("| Submitted Tenders | **").append(submitted).append("** |\n");
        out.append("| Awarded | **").append(awarded).append("** (").append(String.format(Locale.ENGLISH, "%.1f%%", awardPct)).append(") |\n");
        out.append("| Not Awarded | **").append(notAwarded).append("** |\n");
        out.append("| Not Submitted | **").append(notSubmitted).append("** |\n");
        out.append("| Not Awarded · EMD Pending | **").append(emdPendingCount).append("** (").append(formatInr(emdPendingTotal)).append(") |\n");

        List<Map<String, Object>> reminders = newTenderService.getSubmissionRemindersBounded(zone, Math.min(limit, 10));
        if (!reminders.isEmpty()) {
            out.append("\n**Upcoming Submission Deadlines** (`").append(zone.getId()).append("`):\n");
            reminders.forEach(r ->
                    out.append("• Tender ID: **").append(orDash(str(r.get("tenderId")))).append("** | Pkg: ")
                            .append(orDash(str(r.get("packageOrNotice")))).append(" — Due `")
                            .append(formatAnyDateTime(r.get("lastSubmissionDatetime"))).append("` · **")
                            .append(orDash(str(r.get("timeLeftText")))).append("**\n"));
        }

        if (containsAny(q, "emd pending", "not awarded") && emdPendingCount > 0) {
            List<NewTender> list = newTenderRepository.findNotAwardedEmdPendingBounded(PageRequest.of(0, limit));
            out.append("\n**Not Awarded · Pending EMD List:**\n");
            list.forEach(t -> out.append("• Tender ID: **").append(orDash(t.getTenderId())).append("** — EMD **")
                    .append(formatInr(t.getEmdAmt())).append("** (Position: ").append(orDash(t.getOurPosition())).append(")\n"));
        }
    }

    private void appendRaBillsSummary(StringBuilder sb) {
        Object[] stats = unwrapSingleRow(raBillRepository.summarizeAllBills());
        List<Object[]> byStatus = raBillRepository.countBillsByStatus();
        sb.append("=== RA BILLS ===\n");
        sb.append("Total Bills: ").append(toLong(stats, 0))
                .append(" | Gross Billed: ").append(formatInr(toBd(stats, 1)))
                .append(" | Net Payment: ").append(formatInr(toBd(stats, 2)))
                .append(" | Status Counts: ").append(formatObjectPairs(byStatus)).append("\n");
        raBillRepository.findRecentBills(PageRequest.of(0, 20)).forEach(b ->
                sb.append("- ").append(orDash(b.getRaBillNumber()))
                        .append(" | Project: ").append(billProjectLabel(b))
                        .append(" | Gross: ").append(formatInr(billGross(b)))
                        .append(" | Net: ").append(formatInr(b.getNetPayment()))
                        .append(" | Status: ").append(orDash(b.getStatus()))
                        .append(" | Date: ").append(formatDate(b.getDateOfBill())).append("\n"));
        sb.append("\n");
    }

    private void appendRaBillsReadable(StringBuilder out, int limit) {
        Object[] stats = unwrapSingleRow(raBillRepository.summarizeAllBills());
        long total = toLong(stats, 0);
        out.append("### RA Bills (").append(total).append(" Total)\n");
        out.append("Gross Billed: **").append(formatInr(toBd(stats, 1)))
                .append("** · Net Payment: **").append(formatInr(toBd(stats, 2))).append("**\n");
        List<RaBill> recent = raBillRepository.findRecentBills(PageRequest.of(0, limit));
        if (!recent.isEmpty()) {
            out.append("\n").append(buildRaBillTableRows(recent));
            out.append("\n_Showing latest ").append(recent.size()).append(" bill(s) via indexed LIMIT query._\n");
        }
    }

    private String buildRaBillTable(String title, List<RaBill> bills) {
        return "### " + title + "\n" + buildRaBillTableRows(bills);
    }

    private String buildRaBillTableRows(List<RaBill> bills) {
        StringBuilder out = new StringBuilder();
        out.append("| Bill | Project | Gross | Net Payment | Date |\n| --- | --- | --- | --- | --- |\n");
        for (RaBill b : bills) {
            out.append("| ").append(safePipe(orDash(b.getRaBillNumber())))
                    .append(" | ").append(safePipe(billProjectLabel(b)))
                    .append(" | ").append(formatInr(billGross(b)))
                    .append(" | **").append(formatInr(b.getNetPayment())).append("**")
                    .append(" | ").append(formatDate(b.getDateOfBill())).append(" |\n");
        }
        return out.toString();
    }

    private void appendDepositsSummary(StringBuilder sb, ZoneId zone) {
        Object[] stats = unwrapSingleRow(depositRepository.summarizePositiveDeposits());
        List<Object[]> byType = depositRepository.summarizePositiveDepositsByType();
        List<Map<String, Object>> alerts = depositService.getActiveLiabilityAlertsBounded(zone, 20);
        sb.append("=== DEPOSITS & LIABILITY ALERTS ===\n");
        sb.append("Active Entries (>₹0): ").append(toLong(stats, 0))
                .append(" | Received: ").append(formatInr(toBd(stats, 1)))
                .append(" | Pending/Not Received: ").append(formatInr(toBd(stats, 2)))
                .append(" | Totals By Type: ").append(formatTypeTotals(byType))
                .append(" | Active SD/RM Alerts: ").append(alerts.size()).append("\n");
        alerts.forEach(a -> sb.append("- Alert: ").append(orDash(str(a.get("projectName"))))
                .append(" | Type=").append(orDash(str(a.get("depositType"))))
                .append(" | Amount=").append(formatInr(toBigDecimal(a.get("amount"))))
                .append(" | Level=").append(orDash(str(a.get("alertLevel"))))
                .append(" | EndDate=").append(orDash(str(a.get("liabilityEndDate"))))
                .append(" | Remaining=").append(orDash(str(a.get("timeRemainingText")))).append("\n"));
        sb.append("\n");
    }

    private void appendDepositsReadable(StringBuilder out, String q, ZoneId zone, int limit) {
        // Focused mode for alert-only queries (e.g. "SD / RM alerts?")
        boolean alertOnly = containsAny(q, "alert", "alerts", "liability", "dlp", "overdue")
                && !containsAny(q, "balance", "total", "withheld", "withold", "pending", "received", "released", "breakdown");
        if (alertOnly) {
            appendSdRmAlertsFocused(out, zone, limit);
            return;
        }

        // Focused mode for a specific deposit type (e.g. "Withheld Balance", "Total SD", "RM pending", "EMD status")
        List<String> requestedTypes = detectRequestedDepositTypes(q);
        if (!requestedTypes.isEmpty()) {
            appendDepositTypesFocused(out, q, requestedTypes, limit);
            return;
        }

        // Full Deposits overview (only when user asks broadly about "deposits")
        Object[] stats = unwrapSingleRow(depositRepository.summarizePositiveDeposits());
        List<Object[]> byType = depositRepository.summarizePositiveDepositsByType();
        List<Map<String, Object>> alerts = depositService.getActiveLiabilityAlertsBounded(zone, Math.min(limit, 10));

        out.append("### Deposits Overview (> ₹0)\n");
        out.append("| Metric | Amount / Count |\n| --- | --- |\n");
        out.append("| Total Active Entries | **").append(toLong(stats, 0)).append("** |\n");
        out.append("| Received / Released | **").append(formatInr(toBd(stats, 1))).append("** |\n");
        out.append("| Pending / Balance | **").append(formatInr(toBd(stats, 2))).append("** |\n");
        out.append("| Active SD / RM Alerts | **").append(alerts.size()).append("** |\n");

        if (!byType.isEmpty()) {
            out.append("\n**Breakdown by Deposit Type:**\n| Type | Total Amount |\n| --- | --- |\n");
            for (Object[] row : byType) {
                out.append("| ").append(row[0]).append(" | **").append(formatInr(toBd(row, 1))).append("** |\n");
            }
        }

        String statusMode = detectDepositStatusMode(q);
        if (!"ALL".equals(statusMode)) {
            appendDepositRowsTable(out, depositRepository.findPositiveDepositsBounded(null, statusMode, PageRequest.of(0, limit)),
                    statusMode.equals("RECEIVED") ? "Received Deposit Entries" : "Pending / Not Received Deposit Entries");
        }

        if (!alerts.isEmpty()) {
            appendAlertsBulletList(out, alerts, zone);
        }
    }

    private void appendSdRmAlertsFocused(StringBuilder out, ZoneId zone, int limit) {
        List<Map<String, Object>> alerts = depositService.getActiveLiabilityAlertsBounded(zone, Math.min(limit, 15));
        out.append("### SD / RM Liability Alerts (").append(alerts.size()).append(")\n");
        if (alerts.isEmpty()) {
            Object[] rmSdStats = unwrapSingleRow(depositRepository.summarizePositiveByTypes(List.of("sd", "rm_first", "rm_last")));
            out.append("No active SD / RM liability alerts right now. ✅\n\n");
            out.append("| Metric | Amount |\n| --- | --- |\n");
            out.append("| Total SD + RM (> ₹0) | **").append(formatInr(toBd(rmSdStats, 1))).append("** |\n");
            out.append("| Released / Received | **").append(formatInr(toBd(rmSdStats, 2))).append("** |\n");
            out.append("| Balance / Pending | **").append(formatInr(toBd(rmSdStats, 3))).append("** |\n");
            return;
        }
        appendAlertsBulletList(out, alerts, zone);
    }

    private void appendAlertsBulletList(StringBuilder out, List<Map<String, Object>> alerts, ZoneId zone) {
        out.append("\n**Active SD / RM Liability Alerts** (`").append(zone.getId()).append("`):\n");
        alerts.forEach(a -> out.append("• **").append(orDash(str(a.get("projectName")))).append("** — ")
                .append(orDash(str(a.get("depositType")))).append(" · **")
                .append(formatInr(toBigDecimal(a.get("amount")))).append("** · ")
                .append(orDash(str(a.get("alertLevel")))).append(" (")
                .append(orDash(str(a.get("timeRemainingText")))).append(")\n"));
    }

    private void appendDepositTypesFocused(StringBuilder out, String q, List<String> typesLower, int limit) {
        Object[] stats = unwrapSingleRow(depositRepository.summarizePositiveByTypes(typesLower));
        long totalCount = toLong(stats, 0);
        BigDecimal total = toBd(stats, 1);
        BigDecimal received = toBd(stats, 2);
        BigDecimal pending = toBd(stats, 3);
        long receivedCount = toLong(stats, 4);
        long pendingCount = toLong(stats, 5);
        String label = formatDepositTypesLabel(typesLower);
        String statusMode = detectDepositStatusMode(q);

        if ("PENDING".equals(statusMode)) {
            out.append("### Pending ").append(label).append(" — **").append(formatInr(pending)).append("**\n");
            out.append("**").append(pendingCount).append(" pending entry(ies)** out of **").append(totalCount)
                    .append(" total** (`Total: ").append(formatInr(total))
                    .append("` · `Received: ").append(formatInr(received)).append("`).\n");
        } else if ("RECEIVED".equals(statusMode)) {
            out.append("### Received / Released ").append(label).append(" — **").append(formatInr(received)).append("**\n");
            out.append("**").append(receivedCount).append(" received entry(ies)** out of **").append(totalCount)
                    .append(" total** (`Total: ").append(formatInr(total))
                    .append("` · `Pending Balance: ").append(formatInr(pending)).append("`).\n");
        } else {
            out.append("### ").append(label).append(" Balance & Summary\n");
            out.append("| Metric | Value |\n| --- | --- |\n");
            out.append("| Active Entries (> ₹0) | **").append(totalCount).append("** |\n");
            out.append("| Total ").append(label).append(" | **").append(formatInr(total)).append("** |\n");
            out.append("| Released / Received (").append(receivedCount).append(") | **").append(formatInr(received)).append("** |\n");
            out.append("| **Balance / Pending (").append(pendingCount).append(")** | **").append(formatInr(pending)).append("** |\n");
        }

        List<ProjectDeposit> rows = depositRepository.findPositiveByTypesBounded(typesLower, statusMode, PageRequest.of(0, limit));
        if (rows.isEmpty()) {
            out.append("\nNo matching ").append("ALL".equals(statusMode) ? "" : statusMode.toLowerCase(Locale.ENGLISH) + " ")
                    .append(label).append(" entries found.\n");
            return;
        }
        String tableHeading = switch (statusMode) {
            case "PENDING" -> "Pending " + label + " Entries";
            case "RECEIVED" -> "Received " + label + " Entries";
            default -> "All " + label + " Entries";
        };
        appendDepositRowsTable(out, rows, tableHeading);
    }

    private void appendDepositRowsTable(StringBuilder out, List<ProjectDeposit> rows, String heading) {
        if (rows.isEmpty()) return;
        out.append("\n**").append(heading).append(":**\n");
        out.append("| Project | Type | Amount | Status | Release Date |\n| --- | --- | --- | --- | --- |\n");
        for (ProjectDeposit d : rows) {
            String proj = d.getProject() != null ? firstNonBlank(d.getProject().getPackageNo(), d.getProject().getTenderId(), "-") : "-";
            out.append("| ").append(safePipe(proj))
                    .append(" | ").append(safePipe(orDash(d.getDepositType())))
                    .append(" | **").append(formatInr(d.getAmount())).append("**")
                    .append(" | ").append(safePipe(orDash(d.getStatus())))
                    .append(" | ").append(formatDate(d.getReleaseDate())).append(" |\n");
        }
    }

    private List<String> detectRequestedDepositTypes(String q) {
        List<String> types = new ArrayList<>();
        if (containsAny(q, "withheld", "withold")) types.add("withheld");
        if (containsAny(q, "additional sd")) types.add("additional sd");
        if (containsAny(q, "first rm") || containsWord(q, "rm1")) types.add("rm_first");
        if (containsAny(q, "last rm") || containsWord(q, "rm2")) types.add("rm_last");
        if (containsAny(q, "retention") || (containsWord(q, "rm") && !types.contains("rm_first") && !types.contains("rm_last"))) {
            types.add("rm_first");
            types.add("rm_last");
        }
        if (containsWord(q, "emd")) types.add("emd");
        if ((containsAny(q, "security deposit") || containsWord(q, "sd")) && !types.contains("additional sd")) {
            types.add("sd");
        }
        return types;
    }

    private String formatDepositTypesLabel(List<String> typesLower) {
        if (typesLower.size() == 1) {
            return switch (typesLower.get(0)) {
                case "withheld" -> "Withheld";
                case "sd" -> "Security Deposit (SD)";
                case "additional sd" -> "Additional SD";
                case "rm_first" -> "First RM";
                case "rm_last" -> "Last RM";
                case "emd" -> "EMD";
                default -> typesLower.get(0).toUpperCase(Locale.ENGLISH);
            };
        }
        if (typesLower.size() == 2 && typesLower.contains("rm_first") && typesLower.contains("rm_last")) {
            return "Retention Money (RM)";
        }
        return typesLower.stream()
                .map(t -> t.toUpperCase(Locale.ENGLISH))
                .collect(Collectors.joining(" + "));
    }

    private String detectDepositStatusMode(String q) {
        boolean asksPending = containsAny(q, "not received", "unreleased", "pending", "baki", "unpaid");
        boolean asksReceived = containsAny(q, "received", "released", "cleared", "paid");
        if (asksPending && !asksReceived) {
            return "PENDING";
        }
        if (asksReceived && !asksPending) {
            return "RECEIVED";
        }
        return "ALL";
    }

    private com.krs.backend.models.User resolveUserSafe(String username) {
        if (username == null || username.isBlank()) return null;
        return userRepository.findUserByUsername(username);
    }

    private boolean isTaskAdmin(com.krs.backend.models.User user) {
        if (user == null || user.getRoles() == null) return false;
        return user.getRoles().stream().anyMatch(r -> {
            String n = r.getName() != null ? r.getName().toUpperCase(Locale.ENGLISH) : "";
            return n.contains("SUPER_ADMIN") || n.equals("ADMIN") || n.equals("ROLE_ADMIN");
        });
    }

    private void appendTasksSummary(StringBuilder sb, String username, LocalDate today) {
        com.krs.backend.models.User current = resolveUserSafe(username);
        boolean admin = isTaskAdmin(current);
        if (!admin && current == null) {
            return;
        }
        Object[] stats = admin
                ? unwrapSingleRow(todoGoalRepository.summarizePendingTodos(today))
                : unwrapSingleRow(todoGoalRepository.summarizePendingTodosForUser(current.getId(), today));
        List<TodoGoal> rows = admin
                ? todoGoalRepository.findPendingTodosBounded(PageRequest.of(0, 15))
                : todoGoalRepository.findPendingTodosForUserBounded(current.getId(), PageRequest.of(0, 15));
        sb.append("=== DASHBOARD TODOS & DAILY TASKS (").append(admin ? "Admin: All Users" : "My Assigned Tasks Only")
                .append(" | Today: ").append(today.format(DATE_FMT)).append(") ===\n");
        sb.append("Pending=").append(toLong(stats, 0))
                .append(" | DueToday=").append(toLong(stats, 1))
                .append(" | Overdue=").append(toLong(stats, 2))
                .append(" | Upcoming=").append(toLong(stats, 3)).append("\n");
        rows.forEach(t -> sb.append("- [").append(t.getPriority() != null ? t.getPriority().name() : "-")
                .append(" | ").append(t.getTaskStatus() != null ? t.getTaskStatus() : "Pending")
                .append(t.getAssignedTo() != null ? " | Assigned: " + t.getAssignedTo().getUsername() : "")
                .append(" | Due: ").append(formatDate(t.getTargetDate())).append("] ")
                .append(clampText(t.getTaskDescription(), 110)).append("\n"));
        sb.append("\n");
    }

    private void appendTasksReadable(StringBuilder out, String q, String username, LocalDate today, int limit) {
        com.krs.backend.models.User current = resolveUserSafe(username);
        boolean admin = isTaskAdmin(current);
        if (!admin && current == null) {
            out.append("No tasks available for your account.\n");
            return;
        }
        Object[] stats = admin
                ? unwrapSingleRow(todoGoalRepository.summarizePendingTodos(today))
                : unwrapSingleRow(todoGoalRepository.summarizePendingTodosForUser(current.getId(), today));
        List<TodoGoal> scopedRows = admin
                ? todoGoalRepository.findPendingTodosBounded(PageRequest.of(0, Math.max(limit, 25)))
                : todoGoalRepository.findPendingTodosForUserBounded(current.getId(), PageRequest.of(0, Math.max(limit, 25)));
        long pendingTotal = toLong(stats, 0);
        long dueToday = toLong(stats, 1);
        long overdue = toLong(stats, 2);
        long upcoming = toLong(stats, 3);
        long projPendingCount = admin ? dailyTaskRepository.countPendingTasks() : 0L;

        if (containsAny(q, "overdue")) {
            List<TodoGoal> overdueRows = scopedRows.stream()
                    .filter(t -> t.getTargetDate() != null && t.getTargetDate().isBefore(today))
                    .limit(limit)
                    .toList();
            out.append("### Overdue Tasks (").append(overdue).append(" Total").append(admin ? "" : " · My Tasks").append(")\n");
            if (overdueRows.isEmpty()) {
                out.append("No overdue tasks! 🎉\n");
            } else {
                overdueRows.forEach(t -> out.append("• **[").append(t.getPriority() != null ? t.getPriority().name() : "-").append("]** ")
                        .append(clampText(t.getTaskDescription(), 110))
                        .append(t.getAssignedTo() != null ? " — _" + t.getAssignedTo().getUsername() + "_" : "")
                        .append(" _(`").append(formatDate(t.getTargetDate())).append("`)_\n"));
            }
            return;
        }
        if (containsAny(q, "today tasks", "tasks today", "due today", "for today") && !containsAny(q, "summary", "all")) {
            List<TodoGoal> todayRows = scopedRows.stream()
                    .filter(t -> today.equals(t.getTargetDate()))
                    .limit(limit)
                    .toList();
            out.append("### Tasks Due Today (").append(dueToday).append(" · ").append(overdue).append(" Overdue Carry-Forward)\n");
            if (todayRows.isEmpty()) {
                out.append("No tasks specifically scheduled for today (").append(formatDate(today)).append(").");
                if (overdue > 0) {
                    out.append(" However, there are **").append(overdue).append(" overdue task(s)** pending — ask `overdue tasks` to list them.");
                }
                out.append("\n");
            } else {
                todayRows.forEach(t -> out.append("• **[").append(t.getPriority() != null ? t.getPriority().name() : "-").append("]** ")
                        .append(clampText(t.getTaskDescription(), 110)).append("\n"));
            }
            return;
        }

        out.append("### Tasks Summary (").append(admin ? "All Users" : "My Assigned Tasks").append(" · As of ").append(today.format(DATE_FMT)).append(")\n");
        out.append("| Bucket | Count |\n| --- | --- |\n");
        out.append("| Due Today | **").append(dueToday).append("** |\n");
        out.append("| Overdue (Carry-Forward) | **").append(overdue).append("** |\n");
        out.append("| Upcoming / Unscheduled | **").append(upcoming).append("** |\n");
        out.append("| Total Pending | **").append(pendingTotal).append("** |\n");
        if (projPendingCount > 0) {
            out.append("| Project Daily Tasks Pending | **").append(projPendingCount).append("** |\n");
        }
        if (pendingTotal == 0 && projPendingCount == 0) {
            out.append("\nAll tasks are completed! 🎉\n");
            return;
        }
        if (pendingTotal > 0) {
            out.append("\n**Pending Tasks:**\n");
            scopedRows.stream().limit(limit).forEach(t -> out.append("• **[").append(t.getPriority() != null ? t.getPriority().name() : "-").append("]** ")
                    .append(clampText(t.getTaskDescription(), 110))
                    .append(t.getTaskStatus() != null ? " — `" + t.getTaskStatus() + "`" : "")
                    .append(t.getAssignedTo() != null ? " · " + t.getAssignedTo().getUsername() : "")
                    .append(" _(").append(taskDateTag(t.getTargetDate(), today)).append(")_\n"));
        }
        if (projPendingCount > 0) {
            List<DailyTask> pRows = dailyTaskRepository.findPendingTasksBounded(PageRequest.of(0, Math.min(limit, 5)));
            out.append("\n**Pending Project Tasks:**\n");
            pRows.forEach(t -> out.append("• ").append(clampText(t.getTaskDescription(), 100))
                    .append(" — Assigned: ").append(orDash(t.getAssignedTo())).append("\n"));
        }
    }

    private String taskDateTag(LocalDate targetDate, LocalDate today) {
        if (targetDate == null) return "No date";
        if (targetDate.equals(today)) return "Today";
        if (targetDate.isBefore(today)) return "Overdue · " + formatDate(targetDate);
        return "Due " + formatDate(targetDate);
    }

    private void appendMasterDataSummary(StringBuilder sb) {
        sb.append("=== MASTER DATA ===\n");
        sb.append("Departments: ").append(departmentMasterRepository.count())
                .append(" | Reference Persons: ").append(refPersonMasterRepository.count())
                .append(" | Related To: ").append(relatedToMasterRepository.count()).append("\n\n");
    }

    private void appendMasterDataReadable(StringBuilder out, Map<String, String> deptNames) {
        long deptCount = departmentMasterRepository.count();
        long refCount = refPersonMasterRepository.count();
        long relCount = relatedToMasterRepository.count();
        out.append("### Master Data\n");
        out.append("| Master Table | Records |\n| --- | --- |\n");
        out.append("| Departments | **").append(deptCount).append("** |\n");
        out.append("| Reference Persons | **").append(refCount).append("** |\n");
        out.append("| Related To Categories | **").append(relCount).append("** |\n");
        if (!deptNames.isEmpty()) {
            out.append("\n**Sample Departments:** ").append(deptNames.values().stream().limit(10).collect(Collectors.joining(", ")));
            if (deptCount > 10) out.append(" (+").append(deptCount - 10).append(" more)");
            out.append("\n");
        }
    }

    private void appendUsersSummary(StringBuilder sb) {
        Object[] stats = unwrapSingleRow(userRepository.summarizeUsers());
        List<Object[]> byRole = userRepository.countUsersByRole();
        sb.append("=== USERS (COUNTS ONLY — NO PASSWORDS/EMAILS) ===\n");
        sb.append("Total Users: ").append(toLong(stats, 0))
                .append(" | Active: ").append(toLong(stats, 1))
                .append(" | Role Counts: ").append(formatObjectPairs(byRole)).append("\n\n");
    }

    private void appendUsersReadable(StringBuilder out) {
        Object[] stats = unwrapSingleRow(userRepository.summarizeUsers());
        List<Object[]> byRole = userRepository.countUsersByRole();
        out.append("### Users & Roles\n");
        out.append("Active accounts: **").append(toLong(stats, 1)).append("** of **").append(toLong(stats, 0)).append("** total.\n");
        if (!byRole.isEmpty()) {
            out.append("| Role | Users |\n| --- | --- |\n");
            for (Object[] r : byRole) {
                out.append("| ").append(r[0]).append(" | **").append(toLong(r, 1)).append("** |\n");
            }
        }
    }

    private void appendErrorLogsSummary(StringBuilder sb, ZoneId zone) {
        sb.append("=== SYSTEM ERROR LOGS ===\nTotal Logged Errors: ").append(errorLogRepository.count()).append("\n");
        errorLogRepository.findAllByOrderByTimestampDesc(PageRequest.of(0, 5)).getContent().forEach(e ->
                sb.append("- ").append(orDash(e.getErrorType())).append(" | ").append(orDash(e.getEndpoint()))
                        .append(" | ").append(formatServerTimestampForUser(e.getTimestamp(), zone)).append("\n"));
        sb.append("\n");
    }

    private void appendErrorLogsReadable(StringBuilder out, ZoneId zone, int limit) {
        long total = errorLogRepository.count();
        List<SystemErrorLog> latest = errorLogRepository.findAllByOrderByTimestampDesc(PageRequest.of(0, limit)).getContent();
        out.append("### System Error Logs (").append(total).append(" Total)\n");
        if (latest.isEmpty()) {
            out.append("No error logs recorded. ✅\n");
            return;
        }
        out.append("| Type | Endpoint | Status | Time (").append(zone.getId()).append(") |\n| --- | --- | --- | --- |\n");
        for (SystemErrorLog e : latest) {
            out.append("| ").append(safePipe(orDash(e.getErrorType())))
                    .append(" | ").append(safePipe(orDash(e.getEndpoint())))
                    .append(" | ").append(e.getStatusCode() != null ? e.getStatusCode() : "-")
                    .append(" | ").append(formatServerTimestampForUser(e.getTimestamp(), zone)).append(" |\n");
        }
    }

    private void appendEmailSummary(StringBuilder sb, LocalDate today) {
        sb.append("=== EMAIL & 2FA ===\nTemplates: ").append(emailTemplateRepository.count())
                .append(" | Sent Today: ").append(emailLogRepository.countBySentDateAndStatus(today, "SENT"))
                .append(" | Failed Today: ").append(emailLogRepository.countBySentDateAndStatus(today, "FAILED")).append("\n\n");
    }

    private void appendEmailReadable(StringBuilder out, LocalDate today) {
        long templates = emailTemplateRepository.count();
        long sentToday = emailLogRepository.countBySentDateAndStatus(today, "SENT");
        long failedToday = emailLogRepository.countBySentDateAndStatus(today, "FAILED");
        List<EmailLog> recent = emailLogRepository.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, 1)).getContent();
        out.append("### Email & 2FA Overview\n");
        out.append("| Metric | Value |\n| --- | --- |\n");
        out.append("| Active Templates | **").append(templates).append("** |\n");
        out.append("| Sent Today | **").append(sentToday).append("** |\n");
        out.append("| Failed Today | **").append(failedToday).append("** |\n");
        if (!recent.isEmpty()) {
            out.append("\n_Latest template code: `").append(orDash(recent.get(0).getTemplateCode())).append("` (").append(orDash(recent.get(0).getStatus())).append("). Recipient emails are hidden for privacy._\n");
        }
    }

    private void appendBackupSummary(StringBuilder sb, ZoneId zone) {
        long total = backupHistoryRepository.count();
        DbBackupHistory latest = backupHistoryRepository.findFirstByOrderByCreatedAtDescIdDesc();
        DbBackupConfig cfg = backupConfigRepository.findAll(PageRequest.of(0, 1)).stream().findFirst().orElse(null);
        sb.append("=== DATABASE BACKUPS ===\nTotal History Entries: ").append(total);
        if (cfg != null) {
            sb.append(" | Auto-Scheduler: ").append(Boolean.TRUE.equals(cfg.getSchedulerEnabled()) ? "ENABLED (" + orDash(cfg.getFrequency()) + ")" : "PAUSED");
        }
        sb.append("\n");
        if (latest != null) {
            sb.append("Latest: ").append(orDash(latest.getOperationType()))
                    .append(" | Status: ").append(orDash(latest.getStatus()))
                    .append(" | Time (").append(zone.getId()).append("): ").append(formatServerTimestampForUser(latest.getCreatedAt(), zone)).append("\n");
        }
        sb.append("\n");
    }

    private void appendBackupReadable(StringBuilder out, ZoneId zone) {
        long total = backupHistoryRepository.count();
        DbBackupHistory latest = backupHistoryRepository.findFirstByOrderByCreatedAtDescIdDesc();
        DbBackupConfig cfg = backupConfigRepository.findAll(PageRequest.of(0, 1)).stream().findFirst().orElse(null);
        out.append("### Database Backups\n");
        out.append("| Metric | Value |\n| --- | --- |\n");
        out.append("| Total Records | **").append(total).append("** |\n");
        if (cfg != null) {
            out.append("| Auto-Scheduler | **").append(Boolean.TRUE.equals(cfg.getSchedulerEnabled()) ? "Enabled (" + orDash(cfg.getFrequency()) + ")" : "Paused").append("** |\n");
        }
        if (latest != null) {
            out.append("| Latest Operation | **").append(orDash(latest.getOperationType())).append("** (").append(orDash(latest.getStatus())).append(") |\n");
            out.append("| Latest Time (").append(zone.getId()).append(") | ").append(formatServerTimestampForUser(latest.getCreatedAt(), zone)).append(" |\n");
        }
    }

    private Map<Long, BigDecimal> loadApprovalSumsForProjects(List<Project> projects) {
        List<Long> ids = projects.stream()
                .map(Project::getId)
                .filter(id -> id != null)
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, BigDecimal> map = new HashMap<>();
        try {
            for (Object[] row : approvalRepository.sumAmountByProjectIds(ids)) {
                if (row[0] instanceof Long pid) {
                    map.put(pid, toBd(row, 1));
                }
            }
        } catch (RuntimeException ignored) {
            // Safe fallback if approval sum query fails
        }
        return map;
    }

    private Map<String, String> loadDepartmentMapBounded() {
        try {
            return departmentMasterRepository.findAll(PageRequest.of(0, 200)).getContent().stream()
                    .filter(d -> d != null && d.getId() != null && d.getName() != null)
                    .collect(Collectors.toMap(d -> String.valueOf(d.getId()), DepartmentMaster::getName, (a, b) -> a));
        } catch (RuntimeException ignored) {
            // Safe fallback if master lookup is unavailable
            return Map.of();
        }
    }

    private int extractRequestedLimit(String q, int fallback) {
        Matcher m1 = LIMIT_PATTERN.matcher(q);
        if (m1.find()) {
            return clampLimit(Integer.parseInt(m1.group(1)));
        }
        Matcher m2 = RECORDS_LIMIT_PATTERN.matcher(q);
        if (m2.find()) {
            return clampLimit(Integer.parseInt(m2.group(1)));
        }
        return fallback;
    }

    private int clampLimit(int n) {
        return Math.min(Math.max(n, 1), MAX_LIST_LIMIT);
    }

    private Object[] unwrapSingleRow(Object[] raw) {
        if (raw == null || raw.length == 0) {
            return new Object[0];
        }
        if (raw.length == 1 && raw[0] instanceof Object[] nested) {
            return nested;
        }
        return raw;
    }

    private long toLong(Object[] row, int idx) {
        if (row == null || idx >= row.length || row[idx] == null) return 0L;
        if (row[idx] instanceof Number num) return num.longValue();
        return 0L;
    }

    private BigDecimal toBd(Object[] row, int idx) {
        if (row == null || idx >= row.length || row[idx] == null) return BigDecimal.ZERO;
        if (row[idx] instanceof BigDecimal bd) return bd;
        if (row[idx] instanceof Number num) return BigDecimal.valueOf(num.doubleValue());
        return BigDecimal.ZERO;
    }

    private String formatObjectPairs(List<Object[]> rows) {
        return rows.stream()
                .map(r -> String.valueOf(r[0]) + "=" + toLong(r, 1))
                .collect(Collectors.joining(", "));
    }

    private String formatTypeTotals(List<Object[]> rows) {
        return rows.stream()
                .map(r -> String.valueOf(r[0]) + "=" + formatInr(toBd(r, 1)))
                .collect(Collectors.joining(", "));
    }

    private LocalDate computeLiabilityEnd(Project p) {
        LocalDate baseDate = p.getDlpBaseDate();
        if (baseDate == null || p.getEffectiveDlpMonths() == null || p.getEffectiveDlpMonths() <= 0) {
            return null;
        }
        return baseDate.plusMonths(p.getEffectiveDlpMonths());
    }

    private BigDecimal projectCost(Project p) {
        BigDecimal effective = p.getEffectiveContractAmount();
        if (effective != null && effective.compareTo(BigDecimal.ZERO) > 0) return effective;
        return safeBd(p.getEstimatedTenderCost());
    }

    private BigDecimal billGross(RaBill b) {
        if (b.getGrossBillAmount() != null) return b.getGrossBillAmount();
        return safeBd(b.getTotalRaBillAmount());
    }

    private String billProjectLabel(RaBill b) {
        if (b.getProject() == null) return "-";
        return firstNonBlank(b.getProject().getPackageNo(), b.getProject().getTenderId(), "-");
    }

    private String formatServerTimestampForUser(LocalDateTime serverDt, ZoneId userZone) {
        if (serverDt == null) return "-";
        return serverDt.atZone(ZoneId.systemDefault()).withZoneSameInstant(userZone).format(DT_FMT);
    }

    private String formatAnyDateTime(Object obj) {
        if (obj instanceof LocalDateTime ldt) {
            return ldt.format(DT_FMT);
        }
        if (obj instanceof String s && !s.isBlank()) {
            try {
                return LocalDateTime.parse(s).format(DT_FMT);
            } catch (RuntimeException ignored) {
                // Return raw value if already formatted
                return s;
            }
        }
        return "-";
    }

    private String formatDaysDelta(long daysLeft) {
        if (daysLeft < 0) return "Expired (" + Math.abs(daysLeft) + "d over)";
        if (daysLeft == 0) return "Due Today";
        Period p = Period.between(LocalDate.of(2000, 1, 1), LocalDate.of(2000, 1, 1).plusDays(daysLeft));
        if (p.getYears() > 0) return p.getYears() + "y " + p.getMonths() + "m left";
        return daysLeft + (daysLeft == 1 ? " day left" : " days left");
    }

    private LocalDate laterDate(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private String normalizeQuery(String q) {
        return AiSmartSearchService.normalizeTypos(q);
    }

    private List<String> extractKeywords(String q) {
        String[] parts = q.split("[^a-z0-9/\\-]+");
        List<String> result = new ArrayList<>();
        for (String part : parts) {
            if (part.length() >= 3 && !STOP_WORDS.contains(part)) {
                result.add(part);
            }
        }
        return result;
    }

    private boolean isTimeOrDateQuery(String q) {
        return containsAny(q, "what time", "current time", "timezone", "time zone", "today date", "todays date", "aaj ki date")
                || q.equals("time") || q.equals("date") || q.equals("now") || q.equals("today");
    }

    private boolean isGreetingOrHelpQuery(String q) {
        if (q.equals("hi") || q.equals("hello") || q.equals("hey") || q.equals("hii") || q.equals("namaste") || q.equals("help")) {
            return true;
        }
        return containsAny(q, "what can you", "how to use", "commands", "guide me");
    }

    private boolean isRankingQuery(String q) {
        return containsAny(q, "highest", "largest", "biggest", "maximum", "lowest", "smallest", "minimum", "least")
                || containsAnyWord(q, "max", "min", "top");
    }

    private boolean containsWord(String haystack, String word) {
        Pattern pattern = WORD_PATTERN_CACHE.computeIfAbsent(word,
                w -> Pattern.compile("(?<![a-z0-9])" + Pattern.quote(w) + "(?![a-z0-9])"));
        return pattern.matcher(haystack).find();
    }

    private boolean containsAnyWord(String haystack, String... words) {
        for (String w : words) {
            if (containsWord(haystack, w)) return true;
        }
        return false;
    }

    private String resolveDept(String raw, Map<String, String> deptMap) {
        if (!nonBlank(raw)) return "-";
        String key = raw.trim();
        return deptMap.getOrDefault(key, key);
    }

    public static String formatInr(BigDecimal val) {
        if (val == null) return "₹0";
        boolean neg = val.signum() < 0;
        BigDecimal abs = val.abs().setScale(2, RoundingMode.HALF_UP);
        String plain = abs.toPlainString();
        int dot = plain.indexOf('.');
        String intPart = plain.substring(0, dot);
        String fracPart = plain.substring(dot + 1);

        String formattedInt;
        if (intPart.length() <= 3) {
            formattedInt = intPart;
        } else {
            String last3 = intPart.substring(intPart.length() - 3);
            String rest = intPart.substring(0, intPart.length() - 3);
            StringBuilder grouped = new StringBuilder();
            int len = rest.length();
            for (int i = 0; i < len; i++) {
                grouped.append(rest.charAt(i));
                int remaining = len - i - 1;
                if (remaining > 0 && remaining % 2 == 0) {
                    grouped.append(',');
                }
            }
            formattedInt = grouped + "," + last3;
        }
        String suffix = "00".equals(fracPart) ? "" : "." + fracPart;
        return (neg ? "-₹" : "₹") + formattedInt + suffix;
    }

    private boolean canView(Set<String> allowed, String key) {
        return allowed.contains(key);
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private BigDecimal safeBd(BigDecimal bd) {
        return bd != null ? bd : BigDecimal.ZERO;
    }

    private BigDecimal toBigDecimal(Object obj) {
        if (obj instanceof BigDecimal bd) return bd;
        if (obj instanceof Number num) return BigDecimal.valueOf(num.doubleValue());
        return BigDecimal.ZERO;
    }

    private int orZero(Integer n) {
        return n != null ? n : 0;
    }

    private String formatDate(LocalDate d) {
        return d != null ? d.format(DATE_FMT) : "-";
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (nonBlank(v)) return v.trim();
        }
        return "-";
    }

    private String orDash(String s) {
        return nonBlank(s) ? s.trim() : "-";
    }

    private String clampText(String s, int max) {
        if (!nonBlank(s)) return "-";
        String clean = s.replaceAll("\\s+", " ").trim();
        return clean.length() > max ? clean.substring(0, max - 1) + "…" : clean;
    }

    private String safePipe(String s) {
        return (s == null ? "-" : s).replace("|", "/").replace("\n", " ");
    }

    private boolean nonBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private String str(Object o) {
        return o != null ? String.valueOf(o) : "";
    }
}
