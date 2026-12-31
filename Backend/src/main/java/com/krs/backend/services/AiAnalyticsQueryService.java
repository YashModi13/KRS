package com.krs.backend.services;

import com.krs.backend.models.Approval;
import com.krs.backend.models.NewTender;
import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectDeposit;
import com.krs.backend.models.RaBill;
import com.krs.backend.models.TodoGoal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safe, parameterized JPA CriteriaBuilder dynamic query & analytics engine for the AI chatbox.
 * Supports SQL-style:
 * - Aggregates: SUM, AVG, MIN, MAX, COUNT
 * - GROUP BY (allowlisted categorical fields)
 * - DISTINCT (allowlisted categorical fields)
 * - WHERE: status, deposit type, date/year/month/BETWEEN, numeric thresholds & BETWEEN (k/lakh/crore)
 * - ORDER BY <field> ASC | DESC
 * - LIMIT N and OFFSET M (plus "page P") executed natively in PostgreSQL via setFirstResult/setMaxResults
 * Strictly allowlisted by module, column, and VIEW RBAC permissions — never executes raw user SQL.
 */
@Service
public class AiAnalyticsQueryService {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 25;
    private static final int MAX_OFFSET = 10_000;
    private static final int MAX_GROUPS = 25;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH);

    private static final Map<String, Pattern> WORD_CACHE = new ConcurrentHashMap<>();
    private static final Pattern LAST_N_DAYS_PATTERN = Pattern.compile("\\b(?:last|past|within|previous)\\s+(\\d{1,4})\\s+days?\\b");
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(20\\d{2})\\b");
    private static final Pattern YEAR_BETWEEN_PATTERN = Pattern.compile("\\bbetween\\s+(20\\d{2})\\s+and\\s+(20\\d{2})\\b");
    private static final Pattern DATE_BETWEEN_PATTERN = Pattern.compile("\\bbetween\\s+(\\d{4}-\\d{2}-\\d{2})\\s+and\\s+(\\d{4}-\\d{2}-\\d{2})\\b");
    private static final Pattern NUM_BETWEEN_PATTERN = Pattern.compile(
            "\\bbetween\\s+₹?\\s*([\\d,]+(?:\\.\\d+)?)\\s*(crores?|cr|lakhs?|lacs?|l|thousands?|k)?\\s+and\\s+₹?\\s*([\\d,]+(?:\\.\\d+)?)\\s*(crores?|cr|lakhs?|lacs?|l|thousands?|k)?\\b"
    );
    private static final Pattern ABOVE_PATTERN = Pattern.compile(
            "(?:above|over|more than|greater than|>=|>)\\s*₹?\\s*([\\d,]+(?:\\.\\d+)?)\\s*(crores?|cr|lakhs?|lacs?|l|thousands?|k)?\\b"
    );
    private static final Pattern BELOW_PATTERN = Pattern.compile(
            "(?:below|under|less than|<=|<)\\s*₹?\\s*([\\d,]+(?:\\.\\d+)?)\\s*(crores?|cr|lakhs?|lacs?|l|thousands?|k)?\\b"
    );
    private static final Pattern EXPLICIT_LIMIT_PATTERN = Pattern.compile("\\blimit\\s+(\\d{1,3})\\b");
    private static final Pattern NATURAL_LIMIT_PATTERN = Pattern.compile("\\b(?:top|last|latest|first|recent|only|show)\\s+(\\d{1,2})\\b");
    private static final Pattern COUNT_LIMIT_PATTERN = Pattern.compile("\\b(\\d{1,2})\\s+(?:records?|rows?|projects?|tenders?|bills?|deposits?|tasks?|logs?|entries?)\\b");
    private static final Pattern OFFSET_PATTERN = Pattern.compile("\\b(?:offset|skip)\\s+(\\d{1,5})\\b");
    private static final Pattern PAGE_PATTERN = Pattern.compile("\\bpage\\s+(\\d{1,4})\\b");

    private static final Set<String> DANGEROUS_TABLES = Set.of(
            "users", "email_otp_tokens", "ai_settings", "email_config", "db_backup_config", "roles", "activity_logs"
    );

    @PersistenceContext
    private EntityManager entityManager;

    private final DepartmentMasterService departmentMasterService;

    public AiAnalyticsQueryService(DepartmentMasterService departmentMasterService) {
        this.departmentMasterService = departmentMasterService;
    }

    public boolean isAnalyticsOrQueryRequest(String q) {
        if (q == null || q.isBlank()) {
            return false;
        }
        if (isAggregateQuery(q) || isDistinctQuery(q) || hasRowQueryClauses(q)) {
            return true;
        }
        return false;
    }

    private boolean isAggregateQuery(String q) {
        if (containsWord(q, "avg", "average", "mean", "sum", "min", "minimum", "max", "maximum", "stats", "statistics", "select")) {
            return true;
        }
        if (q.contains("group by") || q.contains("grouped by") || q.contains("wise ") || q.contains("breakdown by")
                || containsAny(q, "by status", "by department", "by dept", "by project", "by type", "by priority", "by result", "by submission")) {
            return true;
        }
        return containsWord(q, "count") && containsAny(q, "by ", "in 20", "between", "this month", "last month", "this year");
    }

    private boolean isDistinctQuery(String q) {
        return containsWord(q, "distinct", "unique");
    }

    private boolean hasRowQueryClauses(String q) {
        if (q.contains("order by") || q.contains("sort by") || q.contains("sorted by")
                || q.contains("sort ") || q.contains("last updated") || q.contains("latest updated")
                || q.contains("recently updated") || q.contains("close date") || q.contains("closed date")
                || q.contains("completion date") || q.contains("offset ") || q.contains("skip ")
                || q.contains("page ") || q.contains("limit ")
                || containsAny(q, "oldest", "newest", "asc", "ascending", "desc", "descending")) {
            return true;
        }
        if (LAST_N_DAYS_PATTERN.matcher(q).find() || ABOVE_PATTERN.matcher(q).find()
                || BELOW_PATTERN.matcher(q).find() || NUM_BETWEEN_PATTERN.matcher(q).find()
                || DATE_BETWEEN_PATTERN.matcher(q).find() || YEAR_BETWEEN_PATTERN.matcher(q).find()) {
            return true;
        }
        return false;
    }

    @Transactional(readOnly = true)
    public String tryExecuteAnalytics(String rawQ, Set<String> allowedViewPages, ZoneId userZone) {
        String q = AiSmartSearchService.normalizeTypos(rawQ);
        if (!isAnalyticsOrQueryRequest(q)) {
            return null;
        }
        for (String blocked : DANGEROUS_TABLES) {
            if (containsWord(q, blocked)) {
                return "For security reasons, dynamic queries cannot access **`" + blocked + "`** (credentials/system configuration).";
            }
        }

        ZoneId zone = userZone != null ? userZone : ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        String module = detectModule(q);
        if (module == null) {
            return null;
        }
        if (!hasModuleAccess(allowedViewPages, module)) {
            return "You do not have **VIEW** permission to query **" + module + "**.";
        }

        AnalyticsRequest req = buildRequest(q, module, today);
        if (isDistinctQuery(q) && !isAggregateQuery(q)) {
            return executeDistinctQuery(req, zone);
        }
        if (!isAggregateQuery(q) && hasRowQueryClauses(q)) {
            return executeRowListQuery(req, zone);
        }
        return executeAggregateQuery(req, zone);
    }

    private String detectModule(String q) {
        // Explicit table / "in <module>" phrases take priority over shared column names
        if (containsAny(q, "from ra_bills", "in ra bill", "ra bill", "ra_bills", "ra bills")) return "RA_BILLS";
        if (containsAny(q, "from approvals", "in approval", "approval", "approvals", "manjuri", "additional amount")) return "APPROVALS";
        if (containsAny(q, "from new_tenders", "in new tender", "new tender", "new_tenders", "new tenders")) return "NEW_TENDERS";
        if (containsAny(q, "from project_deposits", "in deposit", "project_deposits", "deposit", "deposits")) return "DEPOSITS";
        if (containsAny(q, "from projects", "in project", "in projects")) return "PROJECTS";
        if (containsAny(q, "from todo_goals", "todo_goals", "todo", "task", "tasks")) return "TODO_GOALS";

        // Column-word fallback when no explicit table name is provided
        if (containsWord(q, "bill", "bills", "rab", "gst", "tds", "cess", "gross", "net")) return "RA_BILLS";
        if (containsWord(q, "tender", "tenders")) return "NEW_TENDERS";
        if (containsAny(q, "withheld", "withold", "retention", "security deposit") || containsWord(q, "sd", "rm", "rm1", "rm2", "emd")) return "DEPOSITS";
        if (containsAny(q, "project", "projects", "work order", "contract")) return "PROJECTS";
        return null;
    }

    private boolean hasModuleAccess(Set<String> allowed, String module) {
        if ("PROJECTS".equals(module) || "APPROVALS".equals(module)) {
            return allowed.contains(module) || allowed.contains("PROJECTS") || allowed.contains("DASHBOARD");
        }
        if ("TODO_GOALS".equals(module)) {
            return allowed.contains("DAILY_TASKS") || allowed.contains("DASHBOARD");
        }
        return allowed.contains(module);
    }

    private AnalyticsRequest buildRequest(String q, String module, LocalDate today) {
        FieldSpec metric = resolveMetric(module, q);
        GroupSpec groupBy = resolveGroupBy(module, q);
        DateRange dateRange = resolveDateRange(q, today);
        BigDecimal[] betweenNums = parseNumericBetween(q);
        BigDecimal minThreshold = betweenNums != null ? betweenNums[0] : parseThreshold(ABOVE_PATTERN, q);
        BigDecimal maxThreshold = betweenNums != null ? betweenNums[1] : parseThreshold(BELOW_PATTERN, q);
        List<String> functions = resolveFunctions(q);
        int limit = parseLimit(q, DEFAULT_LIMIT);
        int offset = parseOffset(q, limit);
        String sortField = resolveSortField(module, q);
        boolean sortAsc = resolveSortAsc(q);
        return new AnalyticsRequest(module, metric, groupBy, dateRange, minThreshold, maxThreshold,
                functions, limit, offset, sortField, sortAsc, q);
    }

    private int parseLimit(String q, int fallback) {
        for (Pattern p : List.of(EXPLICIT_LIMIT_PATTERN, NATURAL_LIMIT_PATTERN, COUNT_LIMIT_PATTERN)) {
            Matcher m = p.matcher(q);
            if (m.find()) {
                return Math.min(Math.max(Integer.parseInt(m.group(1)), 1), MAX_LIMIT);
            }
        }
        if (containsAny(q, "last updated", "latest updated", "recently updated")
                && !containsAny(q, "bills", "projects", "tenders", "deposits", "approvals")) {
            return 1;
        }
        return fallback;
    }

    private int parseOffset(String q, int limit) {
        Matcher m = OFFSET_PATTERN.matcher(q);
        if (m.find()) {
            return Math.min(Math.max(Integer.parseInt(m.group(1)), 0), MAX_OFFSET);
        }
        Matcher p = PAGE_PATTERN.matcher(q);
        if (p.find()) {
            int page = Math.max(Integer.parseInt(p.group(1)), 1);
            return Math.min((page - 1) * limit, MAX_OFFSET);
        }
        return 0;
    }

    private boolean resolveSortAsc(String q) {
        if (containsWord(q, "asc", "ascending", "oldest", "lowest", "smallest", "earliest", "a-z")) {
            return true;
        }
        if (containsWord(q, "desc", "descending", "newest", "latest", "highest", "largest", "biggest", "z-a")) {
            return false;
        }
        return q.contains("oldest first") || q.contains("lowest first") || q.contains("asc");
    }

    private String resolveSortField(String module, String q) {
        if (containsAny(q, "last updated", "latest updated", "recently updated", "updated date", "updated")) {
            return "updatedAt";
        }
        if (containsAny(q, "created date", "created")) {
            return "createdAt";
        }
        if (containsAny(q, "close date", "closed date", "completion date", "completed date")) {
            return "PROJECTS".equals(module) ? "completionDateActual" : resolveDefaultDateField(module);
        }
        if (containsAny(q, "by date", "order by date", "sort by date", "oldest", "newest", "latest", "earliest", "wo date", "order date", "bill date", "release date")) {
            return resolveDefaultDateField(module);
        }
        if (containsAny(q, "by amount", "by cost", "by value", "highest", "lowest", "largest", "smallest", "by gross", "by net", "by emd")) {
            return resolveMetric(module, q).field();
        }
        if (containsAny(q, "by status", "order by status")) {
            return "NEW_TENDERS".equals(module) ? "tenderResult" : "status";
        }
        if (containsAny(q, "by name", "a-z", "z-a")) {
            return "RA_BILLS".equals(module) ? "raBillNumber" : "id";
        }
        return "id";
    }

    private String resolveDefaultDateField(String module) {
        return switch (module) {
            case "RA_BILLS" -> "dateOfBill";
            case "PROJECTS" -> "workOrderDate";
            case "DEPOSITS" -> "releaseDate";
            case "NEW_TENDERS" -> "lastSubmissionDatetime";
            case "APPROVALS" -> "approvalDate";
            default -> "targetDate";
        };
    }

    private DateFieldSpec resolveFilterDateField(String module, String q) {
        if (containsAny(q, "last updated", "latest updated", "recently updated", "updated date", "updated")) {
            return new DateFieldSpec("updatedAt", true);
        }
        if (containsAny(q, "created date", "created")) {
            return new DateFieldSpec("createdAt", true);
        }
        if ("PROJECTS".equals(module) && containsAny(q, "close date", "closed date", "completion date", "completed date")) {
            return new DateFieldSpec("completionDateActual", false);
        }
        if ("NEW_TENDERS".equals(module) && containsAny(q, "validity")) {
            return new DateFieldSpec("emdValidityDate", false);
        }
        if ("NEW_TENDERS".equals(module) && containsAny(q, "release")) {
            return new DateFieldSpec("emdReleaseDate", false);
        }
        if ("NEW_TENDERS".equals(module) && containsAny(q, "deadline", "submission")) {
            return new DateFieldSpec("lastSubmissionDatetime", true);
        }
        String field = resolveDefaultDateField(module);
        return new DateFieldSpec(field, "lastSubmissionDatetime".equals(field));
    }

    private List<String> resolveFunctions(String q) {
        boolean wantsAll = containsWord(q, "stats", "statistics", "all", "summary")
                || (containsWord(q, "sum") && containsWord(q, "avg"))
                || (containsWord(q, "min") && containsWord(q, "max"));
        if (wantsAll) {
            return List.of("COUNT", "SUM", "AVG", "MIN", "MAX");
        }
        List<String> fns = new ArrayList<>();
        if (containsWord(q, "count")) fns.add("COUNT");
        if (containsWord(q, "sum", "total")) fns.add("SUM");
        if (containsWord(q, "avg", "average", "mean")) fns.add("AVG");
        if (containsWord(q, "min", "minimum", "lowest")) fns.add("MIN");
        if (containsWord(q, "max", "maximum", "highest")) fns.add("MAX");
        return fns.isEmpty() ? List.of("COUNT", "SUM", "AVG", "MIN", "MAX") : fns;
    }

    private FieldSpec resolveMetric(String module, String q) {
        return switch (module) {
            case "RA_BILLS" -> resolveRaBillMetric(q);
            case "PROJECTS" -> resolveProjectMetric(q);
            case "DEPOSITS" -> new FieldSpec("amount", "Amount", "amount");
            case "NEW_TENDERS" -> resolveTenderMetric(q);
            case "APPROVALS" -> new FieldSpec("amount", "Additional Amount", "amount");
            default -> new FieldSpec("id", "Count", "id");
        };
    }

    private FieldSpec resolveRaBillMetric(String q) {
        if (containsAny(q, "net payment", "net_payment") || containsWord(q, "net", "paid")) return new FieldSpec("netPayment", "Net Payment", "net_payment");
        if (containsAny(q, "total gst", "total_gst") || containsWord(q, "gst")) return new FieldSpec("totalGst", "Total GST", "total_gst");
        if (containsWord(q, "tds")) return new FieldSpec("tds2Percent", "TDS", "tds_2_percent");
        if (containsWord(q, "cess")) return new FieldSpec("labourCess1Percent", "Labour Cess", "labour_cess_1_percent");
        if (containsWord(q, "rm", "retention")) return new FieldSpec("rm5Percent", "RM Deduction", "rm_5_percent");
        if (containsWord(q, "withheld", "withold")) return new FieldSpec("withheldAmount", "Withheld Amount", "withheld_amount");
        if (containsAny(q, "liquidity", "damage") || containsWord(q, "ld")) return new FieldSpec("liquidityDamage", "Liquidity Damage", "liquidity_damage");
        return new FieldSpec("grossBillAmount", "Gross Bill Amount", "gross_bill_amount");
    }

    private FieldSpec resolveProjectMetric(String q) {
        if (containsAny(q, "estimated", "est cost", "estimated_cost")) return new FieldSpec("estimatedTenderCost", "Estimated Cost", "estimated_tender_cost");
        if (containsWord(q, "emd")) return new FieldSpec("emdAmt", "EMD Amount", "emd_amt");
        if (containsAny(q, "tender fee") || containsWord(q, "tf")) return new FieldSpec("tenderFee", "Tender Fee", "tender_fee");
        if (containsAny(q, "security deposit") || containsWord(q, "sd")) return new FieldSpec("securityDepositAmount", "Security Deposit", "security_deposit_amount");
        return new FieldSpec("tenderedCost", "Contract Cost", "tendered_cost");
    }

    private FieldSpec resolveTenderMetric(String q) {
        if (containsAny(q, "estimated", "est cost")) return new FieldSpec("estimatedTenderCost", "Estimated Cost", "estimated_tender_cost");
        if (containsAny(q, "quoted", "tendered")) return new FieldSpec("tenderedCost", "Quoted Cost", "tendered_cost");
        if (containsAny(q, "tender fee") || containsWord(q, "tf")) return new FieldSpec("tenderFee", "Tender Fee", "tender_fee");
        return new FieldSpec("emdAmt", "EMD Amount", "emd_amt");
    }

    private GroupSpec resolveGroupBy(String module, String q) {
        boolean wantsGroup = q.contains("group by") || q.contains("grouped by") || q.contains("wise") || q.contains("breakdown")
                || containsAny(q, "by status", "by department", "by dept", "by project", "by type", "by priority", "by result", "by submission");
        if (!wantsGroup) return null;
        return resolveCategoricalField(module, q);
    }

    private GroupSpec resolveCategoricalField(String module, String q) {
        return switch (module) {
            case "RA_BILLS" -> containsWord(q, "project", "projects")
                    ? new GroupSpec("project.tenderId", "Project (Tender ID)", true, false)
                    : new GroupSpec("status", "Status", false, false);
            case "PROJECTS" -> resolveProjectGroup(q);
            case "DEPOSITS" -> resolveDepositGroup(q);
            case "NEW_TENDERS" -> resolveTenderGroup(q);
            case "APPROVALS" -> containsWord(q, "project")
                    ? new GroupSpec("project.tenderId", "Project (Tender ID)", true, false)
                    : new GroupSpec("approvalType", "Approval Type", false, false);
            case "TODO_GOALS" -> new GroupSpec("priority", "Priority", false, false);
            default -> new GroupSpec("status", "Status", false, false);
        };
    }

    private GroupSpec resolveProjectGroup(String q) {
        if (containsWord(q, "department", "dept")) return new GroupSpec("departmentName", "Department", false, true);
        if (containsAny(q, "related to", "related")) return new GroupSpec("relatedTo", "Related To", false, false);
        return new GroupSpec("status", "Status", false, false);
    }

    private GroupSpec resolveDepositGroup(String q) {
        if (containsWord(q, "project")) return new GroupSpec("project.tenderId", "Project (Tender ID)", true, false);
        if (containsWord(q, "status")) return new GroupSpec("status", "Status", false, false);
        return new GroupSpec("depositType", "Deposit Type", false, false);
    }

    private GroupSpec resolveTenderGroup(String q) {
        if (containsAny(q, "emd status")) return new GroupSpec("emdStatus", "EMD Status", false, false);
        if (containsAny(q, "submission")) return new GroupSpec("submissionStatus", "Submission Status", false, false);
        if (containsWord(q, "position")) return new GroupSpec("ourPosition", "Our Position", false, false);
        return new GroupSpec("tenderResult", "Tender Result", false, false);
    }

    private String executeDistinctQuery(AnalyticsRequest req, ZoneId zone) {
        GroupSpec spec = resolveCategoricalField(req.module(), req.rawQuery());
        return switch (req.module()) {
            case "RA_BILLS" -> runDistinct(RaBill.class, "ra_bills", spec, req, zone);
            case "PROJECTS" -> runDistinct(Project.class, "projects", spec, req, zone);
            case "DEPOSITS" -> runDistinct(ProjectDeposit.class, "project_deposits", spec, req, zone);
            case "NEW_TENDERS" -> runDistinct(NewTender.class, "new_tenders", spec, req, zone);
            case "APPROVALS" -> runDistinct(Approval.class, "approvals", spec, req, zone);
            default -> null;
        };
    }

    private <T> String runDistinct(Class<T> cls, String tableName, GroupSpec spec, AnalyticsRequest req, ZoneId zone) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<String> cq = cb.createQuery(String.class);
        Root<T> root = cq.from(cls);
        Expression<String> expr = resolveGroupExpression(root, spec);
        cq.select(expr).distinct(true).orderBy(cb.asc(expr));
        TypedQuery<String> query = entityManager.createQuery(cq);
        query.setFirstResult(req.offset());
        query.setMaxResults(req.limit());
        List<String> values = query.getResultList().stream()
                .filter(v -> v != null && !v.isBlank())
                .toList();
        Map<String, String> deptMap = spec.resolveDept() ? loadDepartmentMap() : Map.of();
        StringBuilder out = new StringBuilder("### DISTINCT ").append(spec.label()).append(" (`").append(tableName).append("`)\n");
        if (values.isEmpty()) {
            out.append("No values found.\n");
        } else {
            values.forEach(v -> out.append("• **").append(safePipe(deptMap.getOrDefault(v.trim(), v))).append("**\n"));
        }
        out.append("\n_Safe DB Query: `SELECT DISTINCT ").append(spec.field()).append(" FROM ").append(tableName)
                .append(" LIMIT ").append(req.limit()).append(" OFFSET ").append(req.offset()).append("` · ").append(zone.getId()).append("_");
        return out.toString();
    }

    private String executeRowListQuery(AnalyticsRequest req, ZoneId zone) {
        return switch (req.module()) {
            case "RA_BILLS" -> runRaBillRows(req, zone);
            case "PROJECTS" -> runProjectRows(req, zone);
            case "DEPOSITS" -> runDepositRows(req, zone);
            case "NEW_TENDERS" -> runTenderRows(req, zone);
            case "APPROVALS" -> runApprovalRows(req, zone);
            case "TODO_GOALS" -> runTodoRows(req, zone);
            default -> null;
        };
    }

    private String runRaBillRows(AnalyticsRequest req, ZoneId zone) {
        boolean showUpdated = "updatedAt".equals(req.sortField()) || "createdAt".equals(req.sortField());
        List<RaBill> rows = fetchEntities(RaBill.class, req, true);
        StringBuilder out = new StringBuilder("### RA Bills Query Result (").append(rows.size()).append(" shown)\n");
        if (rows.isEmpty()) {
            out.append("No RA bills match your criteria.\n");
        } else if (showUpdated) {
            out.append("| Bill | Project | Gross | Net Payment | Updated (").append(zone.getId()).append(") |\n| --- | --- | --- | --- | --- |\n");
            for (RaBill b : rows) {
                String proj = b.getProject() != null ? firstNonBlank(b.getProject().getPackageNo(), b.getProject().getTenderId()) : "-";
                BigDecimal gross = b.getGrossBillAmount() != null ? b.getGrossBillAmount() : b.getTotalRaBillAmount();
                LocalDateTime ts = "createdAt".equals(req.sortField()) ? b.getCreatedAt() : b.getUpdatedAt();
                out.append("| **").append(safePipe(orDash(b.getRaBillNumber()))).append("**")
                        .append(" | ").append(safePipe(proj))
                        .append(" | ").append(AiDbContextService.formatInr(gross))
                        .append(" | **").append(AiDbContextService.formatInr(b.getNetPayment())).append("**")
                        .append(" | ").append(formatServerTimestamp(ts, zone)).append(" |\n");
            }
        } else {
            out.append("| Bill | Project | Gross | Net Payment | Date |\n| --- | --- | --- | --- | --- |\n");
            for (RaBill b : rows) {
                String proj = b.getProject() != null ? firstNonBlank(b.getProject().getPackageNo(), b.getProject().getTenderId()) : "-";
                BigDecimal gross = b.getGrossBillAmount() != null ? b.getGrossBillAmount() : b.getTotalRaBillAmount();
                out.append("| ").append(safePipe(orDash(b.getRaBillNumber())))
                        .append(" | ").append(safePipe(proj))
                        .append(" | ").append(AiDbContextService.formatInr(gross))
                        .append(" | **").append(AiDbContextService.formatInr(b.getNetPayment())).append("**")
                        .append(" | ").append(formatDate(b.getDateOfBill())).append(" |\n");
            }
        }
        appendRowQueryNote(out, "ra_bills", req, zone);
        return out.toString();
    }

    private String runProjectRows(AnalyticsRequest req, ZoneId zone) {
        boolean showCloseDate = "completionDateActual".equals(req.sortField())
                || containsAny(req.rawQuery(), "close date", "closed date", "completion date");
        boolean showUpdated = "updatedAt".equals(req.sortField()) || "createdAt".equals(req.sortField());
        List<Project> rows = fetchEntities(Project.class, req, false);
        Map<String, String> deptMap = loadDepartmentMap();
        StringBuilder out = new StringBuilder("### Projects Query Result (").append(rows.size()).append(" shown)\n");
        if (rows.isEmpty()) {
            out.append("No projects match your criteria.\n");
        } else {
            String dateCol = "WO Date";
            if (showUpdated) {
                dateCol = "Updated (" + zone.getId() + ")";
            } else if (showCloseDate) {
                dateCol = "Closed Date";
            }
            out.append("| Package / Tender | Department | Status | Contract Cost | ").append(dateCol).append(" |\n| --- | --- | --- | --- | --- |\n");
            for (Project p : rows) {
                BigDecimal effectiveContract = p.getEffectiveContractAmount();
                BigDecimal cost = (effectiveContract != null && effectiveContract.compareTo(BigDecimal.ZERO) > 0)
                        ? effectiveContract
                        : p.getEstimatedTenderCost();
                String dept = p.getDepartmentName() != null ? deptMap.getOrDefault(p.getDepartmentName().trim(), p.getDepartmentName()) : "-";
                String dateVal;
                if (showUpdated) {
                    LocalDateTime ts = "createdAt".equals(req.sortField()) ? p.getCreatedAt() : p.getUpdatedAt();
                    dateVal = formatServerTimestamp(ts, zone);
                } else if (showCloseDate) {
                    dateVal = formatDate(p.getCompletionDateActual());
                } else {
                    dateVal = formatDate(p.getWorkOrderDate());
                }
                out.append("| **").append(safePipe(firstNonBlank(p.getPackageNo(), p.getTenderId()))).append("**")
                        .append(" | ").append(safePipe(clamp(dept, 28)))
                        .append(" | ").append(safePipe(orDash(p.getStatus())))
                        .append(" | **").append(AiDbContextService.formatInr(cost)).append("**")
                        .append(" | ").append(dateVal).append(" |\n");
            }
        }
        appendRowQueryNote(out, "projects", req, zone);
        return out.toString();
    }

    private String runDepositRows(AnalyticsRequest req, ZoneId zone) {
        List<ProjectDeposit> rows = fetchEntities(ProjectDeposit.class, req, true);
        StringBuilder out = new StringBuilder("### Deposits Query Result (").append(rows.size()).append(" shown)\n");
        if (rows.isEmpty()) {
            out.append("No deposits match your criteria.\n");
        } else {
            out.append("| Project | Type | Amount | Status | Release Date |\n| --- | --- | --- | --- | --- |\n");
            for (ProjectDeposit d : rows) {
                String proj = d.getProject() != null ? firstNonBlank(d.getProject().getPackageNo(), d.getProject().getTenderId()) : "-";
                out.append("| ").append(safePipe(proj))
                        .append(" | ").append(safePipe(orDash(d.getDepositType())))
                        .append(" | **").append(AiDbContextService.formatInr(d.getAmount())).append("**")
                        .append(" | ").append(safePipe(orDash(d.getStatus())))
                        .append(" | ").append(formatDate(d.getReleaseDate())).append(" |\n");
            }
        }
        appendRowQueryNote(out, "project_deposits", req, zone);
        return out.toString();
    }

    private String runTenderRows(AnalyticsRequest req, ZoneId zone) {
        List<NewTender> rows = fetchEntities(NewTender.class, req, false);
        StringBuilder out = new StringBuilder("### New Tenders Query Result (").append(rows.size()).append(" shown)\n");
        if (rows.isEmpty()) {
            out.append("No tenders match your criteria.\n");
        } else {
            out.append("| Tender ID | Pkg / Notice | Submission | Result | EMD |\n| --- | --- | --- | --- | --- |\n");
            for (NewTender t : rows) {
                out.append("| **").append(safePipe(orDash(t.getTenderId()))).append("**")
                        .append(" | ").append(safePipe(firstNonBlank(t.getPackageNo(), t.getNoticeNo())))
                        .append(" | ").append(safePipe(orDash(t.getSubmissionStatus())))
                        .append(" | ").append(safePipe(orDash(t.getTenderResult())))
                        .append(" | **").append(AiDbContextService.formatInr(t.getEmdAmt())).append("** |\n");
            }
        }
        appendRowQueryNote(out, "new_tenders", req, zone);
        return out.toString();
    }

    private String runApprovalRows(AnalyticsRequest req, ZoneId zone) {
        List<Approval> rows = fetchEntities(Approval.class, req, true);
        StringBuilder out = new StringBuilder("### Approvals Query Result (").append(rows.size()).append(" shown)\n");
        if (rows.isEmpty()) {
            out.append("No approvals match your criteria.\n");
        } else {
            out.append("| Project | Type | Amount | Date | Extension |\n| --- | --- | --- | --- | --- |\n");
            for (Approval a : rows) {
                String proj = a.getProject() != null ? firstNonBlank(a.getProject().getPackageNo(), a.getProject().getTenderId()) : "-";
                out.append("| ").append(safePipe(proj))
                        .append(" | ").append(safePipe(orDash(a.getApprovalType())))
                        .append(" | **").append(AiDbContextService.formatInr(a.getAmount())).append("**")
                        .append(" | ").append(formatDate(a.getApprovalDate()))
                        .append(" | ").append(formatDate(a.getTimeLimitExtensionDate())).append(" |\n");
            }
        }
        appendRowQueryNote(out, "approvals", req, zone);
        return out.toString();
    }

    private String runTodoRows(AnalyticsRequest req, ZoneId zone) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<TodoGoal> cq = cb.createQuery(TodoGoal.class);
        Root<TodoGoal> root = cq.from(TodoGoal.class);
        List<Predicate> preds = new ArrayList<>();
        preds.add(cb.isTrue(root.get("isActive")));
        if (containsWord(req.rawQuery(), "done", "completed")) {
            preds.add(cb.isTrue(root.get("isDone")));
        } else {
            preds.add(cb.or(cb.isNull(root.get("isDone")), cb.isFalse(root.get("isDone"))));
        }
        if (req.dateRange() != null) {
            preds.add(cb.between(root.get("targetDate"), req.dateRange().start(), req.dateRange().end()));
        }
        cq.where(preds.toArray(new Predicate[0]));
        Order order = req.sortAsc() ? cb.asc(root.get("targetDate")) : cb.desc(root.get("targetDate"));
        cq.orderBy(order, cb.desc(root.get("id")));
        TypedQuery<TodoGoal> q = entityManager.createQuery(cq);
        q.setFirstResult(req.offset());
        q.setMaxResults(req.limit());
        List<TodoGoal> rows = q.getResultList();
        StringBuilder out = new StringBuilder("### Tasks Query Result (").append(rows.size()).append(" shown)\n");
        rows.forEach(t -> out.append("• **[").append(t.getPriority() != null ? t.getPriority().name() : "-").append("]** ")
                .append(clamp(t.getTaskDescription(), 110))
                .append(" _(`").append(formatDate(t.getTargetDate())).append("`)_\n"));
        appendRowQueryNote(out, "todo_goals", req, zone);
        return out.toString();
    }

    private <T> List<T> fetchEntities(Class<T> cls, AnalyticsRequest req, boolean fetchProject) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<T> cq = cb.createQuery(cls);
        Root<T> root = cq.from(cls);
        if (fetchProject) {
            root.fetch("project", JoinType.LEFT);
        }
        List<Predicate> predicates = buildPredicates(cb, root, req);
        if (!predicates.isEmpty()) {
            cq.where(predicates.toArray(new Predicate[0]));
        }
        Path<?> sortPath = root.get(req.sortField());
        Order primary = req.sortAsc() ? cb.asc(sortPath) : cb.desc(sortPath);
        if ("id".equals(req.sortField())) {
            cq.orderBy(primary);
        } else {
            cq.orderBy(primary, cb.desc(root.get("id")));
        }
        TypedQuery<T> query = entityManager.createQuery(cq);
        query.setFirstResult(req.offset());
        query.setMaxResults(req.limit());
        return query.getResultList();
    }

    private String executeAggregateQuery(AnalyticsRequest req, ZoneId zone) {
        return switch (req.module()) {
            case "RA_BILLS" -> runAggregate(RaBill.class, "ra_bills", req, zone);
            case "PROJECTS" -> runAggregate(Project.class, "projects", req, zone);
            case "DEPOSITS" -> runAggregate(ProjectDeposit.class, "project_deposits", req, zone);
            case "NEW_TENDERS" -> runAggregate(NewTender.class, "new_tenders", req, zone);
            case "APPROVALS" -> runAggregate(Approval.class, "approvals", req, zone);
            case "TODO_GOALS" -> runTodoAggregate(req, zone);
            default -> null;
        };
    }

    private <T> String runAggregate(Class<T> entityClass, String tableName, AnalyticsRequest req, ZoneId zone) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> cq = cb.createTupleQuery();
        Root<T> root = cq.from(entityClass);

        List<Predicate> predicates = buildPredicates(cb, root, req);
        if (!predicates.isEmpty()) {
            cq.where(predicates.toArray(new Predicate[0]));
        }

        Expression<BigDecimal> metricExpr = resolveMetricExpression(cb, root, req);
        Expression<Long> countExpr = cb.count(root);
        Expression<BigDecimal> rawSumExpr = cb.sum(metricExpr);
        Expression<BigDecimal> sumExpr = cb.coalesce(rawSumExpr, BigDecimal.ZERO);
        Expression<Double> avgExpr = cb.avg(metricExpr);
        Expression<BigDecimal> minExpr = cb.min(metricExpr);
        Expression<BigDecimal> maxExpr = cb.max(metricExpr);

        if (req.groupBy() != null) {
            Expression<String> groupExpr = resolveGroupExpression(root, req.groupBy());
            cq.multiselect(groupExpr.alias("grp"), countExpr.alias("cnt"), sumExpr.alias("sum"),
                    avgExpr.alias("avg"), minExpr.alias("min"), maxExpr.alias("max"));
            cq.groupBy(groupExpr);
            cq.orderBy(req.sortAsc() ? cb.asc(rawSumExpr) : cb.desc(rawSumExpr));
            TypedQuery<Tuple> query = entityManager.createQuery(cq);
            query.setFirstResult(req.offset());
            query.setMaxResults(Math.min(req.limit(), MAX_GROUPS));
            return formatGroupedResult(tableName, req, query.getResultList(), zone);
        }

        cq.multiselect(countExpr.alias("cnt"), sumExpr.alias("sum"),
                avgExpr.alias("avg"), minExpr.alias("min"), maxExpr.alias("max"));
        Tuple row = entityManager.createQuery(cq).getSingleResult();
        return formatSingleResult(tableName, req, row, zone);
    }

    private String runTodoAggregate(AnalyticsRequest req, ZoneId zone) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> cq = cb.createTupleQuery();
        Root<TodoGoal> root = cq.from(TodoGoal.class);
        cq.where(cb.isTrue(root.get("isActive")), cb.or(cb.isNull(root.get("isDone")), cb.isFalse(root.get("isDone"))));

        Expression<String> grp = root.get("priority").as(String.class);
        Expression<Long> cnt = cb.count(root);
        cq.multiselect(grp.alias("grp"), cnt.alias("cnt"));
        cq.groupBy(grp);
        cq.orderBy(req.sortAsc() ? cb.asc(cnt) : cb.desc(cnt));

        List<Tuple> rows = entityManager.createQuery(cq).setMaxResults(MAX_GROUPS).getResultList();
        StringBuilder out = new StringBuilder("### Pending Tasks Analytics (`todo_goals`)\n");
        out.append("| Priority | Count |\n| --- | --- |\n");
        long total = 0L;
        for (Tuple t : rows) {
            long c = t.get("cnt", Long.class) != null ? t.get("cnt", Long.class) : 0L;
            total += c;
            String label = t.get("grp", String.class);
            out.append("| **").append(label != null ? label : "-").append("** | **").append(c).append("** |\n");
        }
        out.append("| **Total Pending** | **").append(total).append("** |\n");
        out.append("\n_Safe DB Query: `COUNT` grouped by `priority` · ").append(zone.getId()).append("_");
        return out.toString();
    }

    private <T> List<Predicate> buildPredicates(CriteriaBuilder cb, Root<T> root, AnalyticsRequest req) {
        List<Predicate> list = new ArrayList<>();
        String q = req.rawQuery();

        if ("PROJECTS".equals(req.module())) {
            list.add(cb.or(cb.isNull(root.get("archivedToNewTender")), cb.isFalse(root.get("archivedToNewTender"))));
            if (containsWord(q, "running", "active")) {
                list.add(cb.not(cb.lower(cb.coalesce(root.get("status"), "")).in("completed", "work completed")));
            } else if (containsWord(q, "completed", "complete")) {
                list.add(cb.lower(cb.coalesce(root.get("status"), "")).in("completed", "work completed"));
            } else if (containsWord(q, "delayed")) {
                list.add(cb.like(cb.lower(cb.coalesce(root.get("status"), "")), "%delayed%"));
            } else if (containsWord(q, "hold")) {
                list.add(cb.like(cb.lower(cb.coalesce(root.get("status"), "")), "%hold%"));
            }
        }
        if ("DEPOSITS".equals(req.module())) {
            list.add(cb.isNotNull(root.get("amount")));
            list.add(cb.greaterThan(root.get("amount"), BigDecimal.ZERO));
            applyDepositTypePredicate(cb, root, q, list);
            boolean asksPending = containsAny(q, "not received", "unreleased", "pending", "baki", "unpaid");
            boolean asksReceived = containsAny(q, "received", "released", "cleared", "paid");
            if (asksPending && !asksReceived) {
                list.add(cb.notEqual(cb.lower(cb.coalesce(root.get("status"), "")), "received"));
            } else if (asksReceived && !asksPending) {
                list.add(cb.equal(cb.lower(cb.coalesce(root.get("status"), "")), "received"));
            }
        }
        if ("NEW_TENDERS".equals(req.module())) {
            list.add(cb.isNull(root.get("awardedProjectId")));
            if (containsAny(q, "not awarded")) {
                list.add(cb.equal(cb.lower(cb.coalesce(root.get("tenderResult"), "")), "not awarded"));
            } else if (containsWord(q, "awarded")) {
                list.add(cb.equal(cb.lower(cb.coalesce(root.get("tenderResult"), "")), "awarded"));
            }
            if (containsAny(q, "not submitted", "unsubmitted")) {
                list.add(cb.notEqual(cb.lower(cb.coalesce(root.get("submissionStatus"), "")), "submitted"));
            } else if (containsWord(q, "submitted")) {
                list.add(cb.equal(cb.lower(cb.coalesce(root.get("submissionStatus"), "")), "submitted"));
            }
        }
        if (req.dateRange() != null) {
            DateFieldSpec df = resolveFilterDateField(req.module(), q);
            if (df.isDateTime()) {
                Path<LocalDateTime> dtp = root.get(df.field());
                list.add(cb.between(dtp, req.dateRange().start().atStartOfDay(), req.dateRange().end().atTime(23, 59, 59)));
            } else {
                Path<LocalDate> dp = root.get(df.field());
                list.add(cb.between(dp, req.dateRange().start(), req.dateRange().end()));
            }
        }
        if (req.minThreshold() != null) {
            list.add(cb.greaterThanOrEqualTo(resolveMetricExpression(cb, root, req), req.minThreshold()));
        }
        if (req.maxThreshold() != null) {
            list.add(cb.lessThanOrEqualTo(resolveMetricExpression(cb, root, req), req.maxThreshold()));
        }
        return list;
    }

    private <T> void applyDepositTypePredicate(CriteriaBuilder cb, Root<T> root, String q, List<Predicate> list) {
        List<String> types = new ArrayList<>();
        if (containsAny(q, "withheld", "withold")) types.add("withheld");
        if (containsAny(q, "additional sd")) types.add("additional sd");
        if (containsAny(q, "first rm") || containsWord(q, "rm1")) types.add("rm_first");
        if (containsAny(q, "last rm") || containsWord(q, "rm2")) types.add("rm_last");
        if (containsWord(q, "retention") || (containsWord(q, "rm") && !types.contains("rm_first") && !types.contains("rm_last"))) {
            types.add("rm_first");
            types.add("rm_last");
        }
        if (containsWord(q, "emd")) types.add("emd");
        if ((containsAny(q, "security deposit") || containsWord(q, "sd")) && !types.contains("additional sd")) {
            types.add("sd");
        }
        if (!types.isEmpty()) {
            list.add(cb.lower(cb.coalesce(root.get("depositType"), "")).in(types));
        }
    }

    private <T> Expression<BigDecimal> resolveMetricExpression(CriteriaBuilder cb, Root<T> root, AnalyticsRequest req) {
        if ("PROJECTS".equals(req.module()) && "tenderedCost".equals(req.metric().field())) {
            return cb.coalesce(root.get("tenderedCost"), root.get("estimatedTenderCost"));
        }
        return root.get(req.metric().field());
    }

    private <T> Expression<String> resolveGroupExpression(Root<T> root, GroupSpec spec) {
        if (spec.joinProject()) {
            Join<Object, Object> join = root.join("project", JoinType.LEFT);
            return join.get("tenderId");
        }
        return root.get(spec.field()).as(String.class);
    }

    private String formatSingleResult(String tableName, AnalyticsRequest req, Tuple row, ZoneId zone) {
        long count = row.get("cnt", Long.class) != null ? row.get("cnt", Long.class) : 0L;
        BigDecimal sum = toBigDecimal(row.get("sum"));
        BigDecimal avg = toBigDecimal(row.get("avg"));
        BigDecimal min = toBigDecimal(row.get("min"));
        BigDecimal max = toBigDecimal(row.get("max"));

        StringBuilder out = new StringBuilder("### SQL Analytics — ").append(req.metric().label())
                .append(" (`").append(tableName).append("`)\n");
        if (count == 0) {
            out.append("No matching records found for your filters.\n");
        } else {
            out.append("| Function | Result |\n| --- | --- |\n");
            for (String fn : req.functions()) {
                appendFunctionMetricRow(out, fn, count, sum, avg, min, max);
            }
        }
        appendQueryAuditNote(out, tableName, req, zone);
        return out.toString();
    }

    private void appendFunctionMetricRow(StringBuilder out, String fn, long count, BigDecimal sum, BigDecimal avg, BigDecimal min, BigDecimal max) {
        switch (fn) {
            case "COUNT" -> out.append("| `COUNT(*)` | **").append(count).append("** record(s) |\n");
            case "SUM" -> out.append("| `SUM` | **").append(AiDbContextService.formatInr(sum)).append("** |\n");
            case "AVG" -> out.append("| `AVG` | **").append(AiDbContextService.formatInr(avg)).append("** |\n");
            case "MIN" -> out.append("| `MIN` | **").append(AiDbContextService.formatInr(min)).append("** |\n");
            case "MAX" -> out.append("| `MAX` | **").append(AiDbContextService.formatInr(max)).append("** |\n");
            default -> {
                // Unsupported function skipped
            }
        }
    }

    private String formatGroupedResult(String tableName, AnalyticsRequest req, List<Tuple> rows, ZoneId zone) {
        Map<String, String> deptMap = req.groupBy().resolveDept() ? loadDepartmentMap() : Map.of();
        StringBuilder out = new StringBuilder("### Grouped Analytics — ").append(req.metric().label())
                .append(" by ").append(req.groupBy().label()).append("\n");
        if (rows.isEmpty()) {
            out.append("No matching records found for your filters.\n");
        } else {
            out.append("| ").append(req.groupBy().label()).append(" | Count | SUM | AVG | MIN | MAX |\n");
            out.append("| --- | --- | --- | --- | --- | --- |\n");
            for (Tuple r : rows) {
                String rawGrp = r.get("grp", String.class);
                String grpKey = rawGrp != null ? rawGrp.trim() : "";
                String grpFallback = rawGrp != null ? rawGrp : "-";
                String grp = deptMap.getOrDefault(grpKey, grpFallback);
                long c = r.get("cnt", Long.class) != null ? r.get("cnt", Long.class) : 0L;
                out.append("| ").append(safePipe(grp))
                        .append(" | ").append(c)
                        .append(" | **").append(AiDbContextService.formatInr(toBigDecimal(r.get("sum")))).append("**")
                        .append(" | ").append(AiDbContextService.formatInr(toBigDecimal(r.get("avg"))))
                        .append(" | ").append(AiDbContextService.formatInr(toBigDecimal(r.get("min"))))
                        .append(" | ").append(AiDbContextService.formatInr(toBigDecimal(r.get("max"))))
                        .append(" |\n");
            }
        }
        appendQueryAuditNote(out, tableName, req, zone);
        return out.toString();
    }

    private void appendQueryAuditNote(StringBuilder out, String tableName, AnalyticsRequest req, ZoneId zone) {
        String filterText = buildFilterText(req);
        out.append("\n_Safe DB Query: `").append(String.join(", ", req.functions()))
                .append("(").append(req.metric().dbColumn()).append(")` on `").append(tableName)
                .append("` (").append(filterText).append(") · `LIMIT ").append(req.limit())
                .append(" OFFSET ").append(req.offset()).append("` · ").append(zone.getId()).append("_");
    }

    private void appendRowQueryNote(StringBuilder out, String tableName, AnalyticsRequest req, ZoneId zone) {
        String filterText = buildFilterText(req);
        out.append("\n_Safe DB Query: `").append(tableName).append("` (").append(filterText)
                .append(") · `ORDER BY ").append(req.sortField()).append(req.sortAsc() ? " ASC" : " DESC")
                .append(" LIMIT ").append(req.limit()).append(" OFFSET ").append(req.offset())
                .append("` · ").append(zone.getId()).append("_");
    }

    private String buildFilterText(AnalyticsRequest req) {
        List<String> parts = new ArrayList<>();
        if (req.dateRange() != null) {
            parts.add("date " + req.dateRange().start() + " to " + req.dateRange().end());
        }
        if (req.minThreshold() != null && req.maxThreshold() != null) {
            parts.add(req.metric().dbColumn() + " BETWEEN " + AiDbContextService.formatInr(req.minThreshold()) + " AND " + AiDbContextService.formatInr(req.maxThreshold()));
        } else if (req.minThreshold() != null) {
            parts.add(req.metric().dbColumn() + " >= " + AiDbContextService.formatInr(req.minThreshold()));
        } else if (req.maxThreshold() != null) {
            parts.add(req.metric().dbColumn() + " <= " + AiDbContextService.formatInr(req.maxThreshold()));
        }
        if (req.groupBy() != null) {
            parts.add("GROUP BY " + req.groupBy().field());
        }
        return parts.isEmpty() ? "no extra filters" : String.join(", ", parts);
    }

    private DateRange resolveDateRange(String q, LocalDate today) {
        Matcher lastN = LAST_N_DAYS_PATTERN.matcher(q);
        if (lastN.find()) {
            int days = Math.min(Math.max(Integer.parseInt(lastN.group(1)), 1), 3650);
            return new DateRange(today.minusDays(days), today);
        }
        Matcher db = DATE_BETWEEN_PATTERN.matcher(q);
        if (db.find()) {
            try {
                LocalDate d1 = LocalDate.parse(db.group(1));
                LocalDate d2 = LocalDate.parse(db.group(2));
                return d1.isAfter(d2) ? new DateRange(d2, d1) : new DateRange(d1, d2);
            } catch (DateTimeParseException ignored) {
                // Fall through to other date patterns
            }
        }
        Matcher yb = YEAR_BETWEEN_PATTERN.matcher(q);
        if (yb.find()) {
            int y1 = Integer.parseInt(yb.group(1));
            int y2 = Integer.parseInt(yb.group(2));
            return new DateRange(LocalDate.of(Math.min(y1, y2), 1, 1), LocalDate.of(Math.max(y1, y2), 12, 31));
        }
        if (q.contains("this month")) {
            YearMonth ym = YearMonth.from(today);
            return new DateRange(ym.atDay(1), ym.atEndOfMonth());
        }
        if (q.contains("last month")) {
            YearMonth ym = YearMonth.from(today).minusMonths(1);
            return new DateRange(ym.atDay(1), ym.atEndOfMonth());
        }
        if (q.contains("this year")) {
            return new DateRange(LocalDate.of(today.getYear(), 1, 1), LocalDate.of(today.getYear(), 12, 31));
        }
        if (q.contains("last year")) {
            int y = today.getYear() - 1;
            return new DateRange(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31));
        }
        Matcher ym = YEAR_PATTERN.matcher(q);
        if (ym.find()) {
            int y = Integer.parseInt(ym.group(1));
            return new DateRange(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31));
        }
        return null;
    }

    private BigDecimal[] parseNumericBetween(String q) {
        Matcher m = NUM_BETWEEN_PATTERN.matcher(q);
        if (!m.find()) return null;
        try {
            BigDecimal v1 = new BigDecimal(m.group(1).replace(",", "")).multiply(unitMultiplier(m.group(2)));
            BigDecimal v2 = new BigDecimal(m.group(3).replace(",", "")).multiply(unitMultiplier(m.group(4)));
            return v1.compareTo(v2) <= 0 ? new BigDecimal[]{v1, v2} : new BigDecimal[]{v2, v1};
        } catch (NumberFormatException ignored) {
            // Ignore malformed numeric BETWEEN tokens
            return null;
        }
    }

    private BigDecimal parseThreshold(Pattern pattern, String q) {
        Matcher m = pattern.matcher(q);
        if (!m.find()) return null;
        try {
            return new BigDecimal(m.group(1).replace(",", "")).multiply(unitMultiplier(m.group(2)));
        } catch (NumberFormatException ignored) {
            // Ignore malformed numeric filter token
            return null;
        }
    }

    private BigDecimal unitMultiplier(String rawUnit) {
        String unit = rawUnit != null ? rawUnit.toLowerCase(Locale.ENGLISH) : "";
        if (unit.startsWith("cr")) return BigDecimal.valueOf(10_000_000L);
        if (unit.startsWith("l")) return BigDecimal.valueOf(100_000L);
        if (unit.startsWith("k") || unit.startsWith("thousand")) return BigDecimal.valueOf(1_000L);
        return BigDecimal.ONE;
    }

    private Map<String, String> loadDepartmentMap() {
        try {
            Map<String, String> map = new LinkedHashMap<>();
            departmentMasterService.getAllDepartmentMasters().forEach(d -> {
                if (d != null && d.getId() != null && d.getName() != null) {
                    map.put(String.valueOf(d.getId()), d.getName());
                }
            });
            return map;
        } catch (RuntimeException ignored) {
            // Safe fallback if department lookup is unavailable
            return Map.of();
        }
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal bd) return bd.setScale(2, RoundingMode.HALF_UP);
        if (val instanceof Number num) return BigDecimal.valueOf(num.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        return BigDecimal.ZERO;
    }

    private boolean containsWord(String haystack, String... words) {
        for (String word : words) {
            Pattern pattern = WORD_CACHE.computeIfAbsent(word,
                    w -> Pattern.compile("(?<![a-z0-9])" + Pattern.quote(w) + "(?![a-z0-9])"));
            if (pattern.matcher(haystack).find()) return true;
        }
        return false;
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private String formatServerTimestamp(LocalDateTime serverDt, ZoneId userZone) {
        if (serverDt == null) return "-";
        return serverDt.atZone(ZoneId.systemDefault()).withZoneSameInstant(userZone).format(DT_FMT);
    }

    private String formatDate(LocalDate d) {
        return d != null ? d.format(DATE_FMT) : "-";
    }

    private String firstNonBlank(String a, String b) {
        if (a != null && !a.trim().isEmpty()) return a.trim();
        if (b != null && !b.trim().isEmpty()) return b.trim();
        return "-";
    }

    private String orDash(String s) {
        return (s != null && !s.trim().isEmpty()) ? s.trim() : "-";
    }

    private String clamp(String s, int max) {
        if (s == null || s.trim().isEmpty()) return "-";
        String clean = s.replaceAll("\\s+", " ").trim();
        return clean.length() > max ? clean.substring(0, max - 1) + "…" : clean;
    }

    private String safePipe(String s) {
        return (s == null ? "-" : s).replace("|", "/").replace("\n", " ");
    }

    private record FieldSpec(String field, String label, String dbColumn) {}
    private record DateFieldSpec(String field, boolean isDateTime) {}
    private record GroupSpec(String field, String label, boolean joinProject, boolean resolveDept) {}
    private record DateRange(LocalDate start, LocalDate end) {}
    private record AnalyticsRequest(
            String module,
            FieldSpec metric,
            GroupSpec groupBy,
            DateRange dateRange,
            BigDecimal minThreshold,
            BigDecimal maxThreshold,
            List<String> functions,
            int limit,
            int offset,
            String sortField,
            boolean sortAsc,
            String rawQuery
    ) {}
}
