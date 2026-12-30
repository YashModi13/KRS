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
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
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
 * Safe, parameterized JPA CriteriaBuilder dynamic analytics engine for the AI chatbox.
 * Supports SQL-style aggregates (SUM, AVG, MIN, MAX, COUNT), GROUP BY, date/year filters,
 * and numeric threshold filters (lakh/crore/k/raw) executed natively in PostgreSQL.
 * Strictly allowlisted by module, column, and VIEW RBAC permissions — never executes raw user SQL.
 */
@Service
public class AiAnalyticsQueryService {

    private static final int MAX_GROUPS = 15;
    private static final Map<String, Pattern> WORD_CACHE = new ConcurrentHashMap<>();
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(20\\d{2})\\b");
    private static final Pattern ABOVE_PATTERN = Pattern.compile(
            "(?:above|over|more than|greater than|>=|>)\\s*₹?\\s*([\\d,]+(?:\\.\\d+)?)\\s*(crores?|cr|lakhs?|lacs?|l|thousands?|k)?\\b"
    );
    private static final Pattern BELOW_PATTERN = Pattern.compile(
            "(?:below|under|less than|<=|<)\\s*₹?\\s*([\\d,]+(?:\\.\\d+)?)\\s*(crores?|cr|lakhs?|lacs?|l|thousands?|k)?\\b"
    );

    private static final Set<String> DANGEROUS_TABLES = Set.of(
            "users", "email_otp_tokens", "ai_settings", "email_config", "db_backup_config", "roles"
    );

    @PersistenceContext
    private EntityManager entityManager;

    private final DepartmentMasterService departmentMasterService;

    public AiAnalyticsQueryService(DepartmentMasterService departmentMasterService) {
        this.departmentMasterService = departmentMasterService;
    }

    public boolean isAnalyticsQuery(String q) {
        if (q == null || q.isBlank()) {
            return false;
        }
        if (containsWord(q, "avg", "average", "mean", "sum", "min", "minimum", "max", "maximum", "stats", "statistics", "select")) {
            return true;
        }
        if (q.contains("group by") || q.contains("grouped by") || q.contains("wise ") || q.contains("breakdown by")
                || containsAny(q, "by status", "by department", "by dept", "by project", "by type", "by priority", "by result", "by submission")) {
            return true;
        }
        if (ABOVE_PATTERN.matcher(q).find() || BELOW_PATTERN.matcher(q).find()) {
            return true;
        }
        return containsWord(q, "count") && (containsAny(q, "by ", "in 20", "this month", "last month", "this year"));
    }

    @Transactional(readOnly = true)
    public String tryExecuteAnalytics(String q, Set<String> allowedViewPages, ZoneId userZone) {
        if (!isAnalyticsQuery(q)) {
            return null;
        }
        // Explicitly reject attempts to query sensitive credential/system tables
        for (String blocked : DANGEROUS_TABLES) {
            if (containsWord(q, blocked)) {
                return "For security reasons, dynamic analytics queries cannot access **`" + blocked + "`** (credentials/system configuration).";
            }
        }

        ZoneId zone = userZone != null ? userZone : ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        String module = detectModule(q);
        if (module == null) {
            return null;
        }
        if (!hasModuleAccess(allowedViewPages, module)) {
            return "You do not have **VIEW** permission to run analytics on **" + module + "**.";
        }

        AnalyticsRequest req = buildRequest(q, module, today);
        return executeCriteriaQuery(req, zone);
    }

    private String detectModule(String q) {
        // Explicit table / "in <module>" phrases take priority over shared column names (emd, sd, rm, withheld)
        if (containsAny(q, "from ra_bills", "in ra bill", "ra bill", "ra_bills", "ra bills")) return "RA_BILLS";
        if (containsAny(q, "from approvals", "in approval", "approval", "approvals", "manjuri", "additional amount")) return "APPROVALS";
        if (containsAny(q, "from new_tenders", "in new tender", "new tender", "new_tenders", "new tenders")) return "NEW_TENDERS";
        if (containsAny(q, "from project_deposits", "in deposit", "project_deposits", "deposit", "deposits")) return "DEPOSITS";
        if (containsAny(q, "from projects", "in project", "in projects")) return "PROJECTS";
        if (containsAny(q, "from todo_goals", "todo_goals", "todo", "task", "tasks")) return "TODO_GOALS";

        // Column-word fallback when no explicit table name is provided
        if (containsWord(q, "bill", "bills", "rab", "gst", "tds", "cess", "gross", "net")) return "RA_BILLS";
        if (containsWord(q, "tender", "tenders")) return "NEW_TENDERS";
        if (containsAny(q, "withheld", "retention", "security deposit") || containsWord(q, "sd", "rm", "rm1", "rm2", "emd")) return "DEPOSITS";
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
        BigDecimal minThreshold = parseThreshold(ABOVE_PATTERN, q);
        BigDecimal maxThreshold = parseThreshold(BELOW_PATTERN, q);
        List<String> functions = resolveFunctions(q);
        return new AnalyticsRequest(module, metric, groupBy, dateRange, minThreshold, maxThreshold, functions, q);
    }

    private List<String> resolveFunctions(String q) {
        List<String> fns = new ArrayList<>();
        boolean wantsAll = containsWord(q, "stats", "statistics", "all", "summary")
                || (containsWord(q, "sum") && containsWord(q, "avg"))
                || (containsWord(q, "min") && containsWord(q, "max"));
        if (wantsAll) {
            return List.of("COUNT", "SUM", "AVG", "MIN", "MAX");
        }
        if (containsWord(q, "count")) fns.add("COUNT");
        if (containsWord(q, "sum", "total")) fns.add("SUM");
        if (containsWord(q, "avg", "average", "mean")) fns.add("AVG");
        if (containsWord(q, "min", "minimum", "lowest")) fns.add("MIN");
        if (containsWord(q, "max", "maximum", "highest")) fns.add("MAX");
        if (fns.isEmpty()) {
            return List.of("COUNT", "SUM", "AVG", "MIN", "MAX");
        }
        return fns;
    }

    private FieldSpec resolveMetric(String module, String q) {
        return switch (module) {
            case "RA_BILLS" -> resolveRaBillMetric(q);
            case "PROJECTS" -> resolveProjectMetric(q);
            case "DEPOSITS" -> new FieldSpec("amount", "Amount", "amount", true);
            case "NEW_TENDERS" -> resolveTenderMetric(q);
            case "APPROVALS" -> new FieldSpec("amount", "Additional Amount", "amount", true);
            default -> new FieldSpec("id", "Count", "id", false);
        };
    }

    private FieldSpec resolveRaBillMetric(String q) {
        if (containsAny(q, "net payment", "net_payment") || containsWord(q, "net", "paid")) {
            return new FieldSpec("netPayment", "Net Payment", "net_payment", true);
        }
        if (containsAny(q, "total gst", "total_gst") || containsWord(q, "gst")) {
            return new FieldSpec("totalGst", "Total GST", "total_gst", true);
        }
        if (containsWord(q, "tds")) {
            return new FieldSpec("tds2Percent", "TDS", "tds_2_percent", true);
        }
        if (containsWord(q, "cess")) {
            return new FieldSpec("labourCess1Percent", "Labour Cess", "labour_cess_1_percent", true);
        }
        if (containsWord(q, "rm", "retention")) {
            return new FieldSpec("rm5Percent", "RM Deduction", "rm_5_percent", true);
        }
        if (containsWord(q, "withheld")) {
            return new FieldSpec("withheldAmount", "Withheld Amount", "withheld_amount", true);
        }
        if (containsAny(q, "liquidity", "damage") || containsWord(q, "ld")) {
            return new FieldSpec("liquidityDamage", "Liquidity Damage", "liquidity_damage", true);
        }
        return new FieldSpec("grossBillAmount", "Gross Bill Amount", "gross_bill_amount", true);
    }

    private FieldSpec resolveProjectMetric(String q) {
        if (containsAny(q, "estimated", "est cost", "estimated_cost")) {
            return new FieldSpec("estimatedTenderCost", "Estimated Cost", "estimated_tender_cost", true);
        }
        if (containsWord(q, "emd")) {
            return new FieldSpec("emdAmt", "EMD Amount", "emd_amt", true);
        }
        if (containsAny(q, "tender fee") || containsWord(q, "tf")) {
            return new FieldSpec("tenderFee", "Tender Fee", "tender_fee", true);
        }
        if (containsAny(q, "security deposit") || containsWord(q, "sd")) {
            return new FieldSpec("securityDepositAmount", "Security Deposit", "security_deposit_amount", true);
        }
        return new FieldSpec("tenderedCost", "Contract Cost", "tendered_cost", true);
    }

    private FieldSpec resolveTenderMetric(String q) {
        if (containsAny(q, "estimated", "est cost")) {
            return new FieldSpec("estimatedTenderCost", "Estimated Cost", "estimated_tender_cost", true);
        }
        if (containsAny(q, "quoted", "tendered")) {
            return new FieldSpec("tenderedCost", "Quoted Cost", "tendered_cost", true);
        }
        if (containsAny(q, "tender fee") || containsWord(q, "tf")) {
            return new FieldSpec("tenderFee", "Tender Fee", "tender_fee", true);
        }
        return new FieldSpec("emdAmt", "EMD Amount", "emd_amt", true);
    }

    private GroupSpec resolveGroupBy(String module, String q) {
        boolean wantsGroup = q.contains("group by") || q.contains("grouped by") || q.contains("by ")
                || q.contains("wise") || q.contains("breakdown");
        if (!wantsGroup) {
            return null;
        }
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
            default -> null;
        };
    }

    private GroupSpec resolveProjectGroup(String q) {
        if (containsWord(q, "department", "dept")) {
            return new GroupSpec("departmentName", "Department", false, true);
        }
        if (containsAny(q, "related to", "related")) {
            return new GroupSpec("relatedTo", "Related To", false, false);
        }
        return new GroupSpec("status", "Status", false, false);
    }

    private GroupSpec resolveDepositGroup(String q) {
        if (containsWord(q, "project")) {
            return new GroupSpec("project.tenderId", "Project (Tender ID)", true, false);
        }
        if (containsWord(q, "status")) {
            return new GroupSpec("status", "Status", false, false);
        }
        return new GroupSpec("depositType", "Deposit Type", false, false);
    }

    private GroupSpec resolveTenderGroup(String q) {
        if (containsAny(q, "emd status")) return new GroupSpec("emdStatus", "EMD Status", false, false);
        if (containsAny(q, "submission")) return new GroupSpec("submissionStatus", "Submission Status", false, false);
        if (containsWord(q, "position")) return new GroupSpec("ourPosition", "Our Position", false, false);
        return new GroupSpec("tenderResult", "Tender Result", false, false);
    }

    private String executeCriteriaQuery(AnalyticsRequest req, ZoneId zone) {
        return switch (req.module()) {
            case "RA_BILLS" -> runAggregate(RaBill.class, "ra_bills", "dateOfBill", req, zone);
            case "PROJECTS" -> runAggregate(Project.class, "projects", "workOrderDate", req, zone);
            case "DEPOSITS" -> runAggregate(ProjectDeposit.class, "project_deposits", "releaseDate", req, zone);
            case "NEW_TENDERS" -> runAggregate(NewTender.class, "new_tenders", "dateOfSub", req, zone);
            case "APPROVALS" -> runAggregate(Approval.class, "approvals", "approvalDate", req, zone);
            case "TODO_GOALS" -> runTodoAggregate(req, zone);
            default -> null;
        };
    }

    private <T> String runAggregate(Class<T> entityClass, String tableName, String dateField, AnalyticsRequest req, ZoneId zone) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> cq = cb.createTupleQuery();
        Root<T> root = cq.from(entityClass);

        List<Predicate> predicates = buildPredicates(cb, root, req, dateField);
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
            cq.orderBy(cb.desc(rawSumExpr));
            List<Tuple> rows = entityManager.createQuery(cq).setMaxResults(MAX_GROUPS).getResultList();
            return formatGroupedResult(tableName, req, rows, zone);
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
        cq.orderBy(cb.desc(cnt));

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
        out.append("\n_Safe DB Query: `COUNT` grouped by `priority` (`is_active = true`, `is_done = false`) · ")
                .append(zone.getId()).append("_");
        return out.toString();
    }

    private <T> List<Predicate> buildPredicates(CriteriaBuilder cb, Root<T> root, AnalyticsRequest req, String dateField) {
        List<Predicate> list = new ArrayList<>();
        String q = req.rawQuery();

        if ("PROJECTS".equals(req.module())) {
            list.add(cb.or(cb.isNull(root.get("archivedToNewTender")), cb.isFalse(root.get("archivedToNewTender"))));
            if (containsWord(q, "running", "active")) {
                list.add(cb.not(cb.lower(cb.coalesce(root.get("status"), "")).in("completed", "work completed")));
            } else if (containsWord(q, "completed", "complete")) {
                list.add(cb.lower(cb.coalesce(root.get("status"), "")).in("completed", "work completed"));
            }
        }
        if ("DEPOSITS".equals(req.module())) {
            list.add(cb.isNotNull(root.get("amount")));
            list.add(cb.greaterThan(root.get("amount"), BigDecimal.ZERO));
            applyDepositTypePredicate(cb, root, q, list);
            if (containsAny(q, "pending", "not received")) {
                list.add(cb.notEqual(cb.lower(cb.coalesce(root.get("status"), "")), "received"));
            } else if (containsWord(q, "received", "released")) {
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
        }

        if (req.dateRange() != null) {
            Path<LocalDate> dp = root.get(dateField);
            list.add(cb.between(dp, req.dateRange().start(), req.dateRange().end()));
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
                String grp = deptMap.getOrDefault(rawGrp != null ? rawGrp.trim() : "", rawGrp != null ? rawGrp : "-");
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
        List<String> parts = new ArrayList<>();
        if (req.dateRange() != null) {
            parts.add("date " + req.dateRange().start() + " to " + req.dateRange().end());
        }
        if (req.minThreshold() != null) {
            parts.add(req.metric().dbColumn() + " >= " + AiDbContextService.formatInr(req.minThreshold()));
        }
        if (req.maxThreshold() != null) {
            parts.add(req.metric().dbColumn() + " <= " + AiDbContextService.formatInr(req.maxThreshold()));
        }
        if (req.groupBy() != null) {
            parts.add("GROUP BY " + req.groupBy().field());
        }
        String filterText = parts.isEmpty() ? "no extra filters" : String.join(", ", parts);
        out.append("\n_Safe DB Query: `").append(String.join(", ", req.functions()))
                .append("(").append(req.metric().dbColumn()).append(")` on `").append(tableName)
                .append("` (").append(filterText).append(") · ").append(zone.getId()).append("_");
    }

    private DateRange resolveDateRange(String q, LocalDate today) {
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

    private BigDecimal parseThreshold(Pattern pattern, String q) {
        Matcher m = pattern.matcher(q);
        if (!m.find()) {
            return null;
        }
        try {
            BigDecimal base = new BigDecimal(m.group(1).replace(",", ""));
            String unit = m.group(2) != null ? m.group(2).toLowerCase(Locale.ENGLISH) : "";
            return base.multiply(unitMultiplier(unit));
        } catch (NumberFormatException ignored) {
            // Ignore malformed numeric filter token
            return null;
        }
    }

    private BigDecimal unitMultiplier(String unit) {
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
            if (pattern.matcher(haystack).find()) {
                return true;
            }
        }
        return false;
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private String safePipe(String s) {
        return (s == null ? "-" : s).replace("|", "/").replace("\n", " ");
    }

    private record FieldSpec(String field, String label, String dbColumn, boolean numeric) {}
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
            String rawQuery
    ) {}
}
