package com.krs.backend.services;

import com.krs.backend.models.DbBackupHistory;
import com.krs.backend.models.NewTender;
import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectDeposit;
import com.krs.backend.models.RaBill;
import com.krs.backend.models.TodoGoal;
import com.krs.backend.models.User;
import com.krs.backend.repositories.DbBackupHistoryRepository;
import com.krs.backend.repositories.NewTenderRepository;
import com.krs.backend.repositories.ProjectDepositRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.repositories.RaBillRepository;
import com.krs.backend.repositories.SystemErrorLogRepository;
import com.krs.backend.repositories.TodoGoalRepository;
import com.krs.backend.repositories.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class AiDbContextService {

    private static final Locale IN_LOCALE = Locale.of("en", "IN");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH);

    private final ProjectRepository projectRepository;
    private final NewTenderRepository newTenderRepository;
    private final RaBillRepository raBillRepository;
    private final ProjectDepositRepository depositRepository;
    private final TodoGoalRepository todoGoalRepository;
    private final UserRepository userRepository;
    private final SystemErrorLogRepository errorLogRepository;
    private final DbBackupHistoryRepository backupHistoryRepository;
    private final DepositService depositService;
    private final NewTenderService newTenderService;

    public AiDbContextService(
            ProjectRepository projectRepository,
            NewTenderRepository newTenderRepository,
            RaBillRepository raBillRepository,
            ProjectDepositRepository depositRepository,
            TodoGoalRepository todoGoalRepository,
            UserRepository userRepository,
            SystemErrorLogRepository errorLogRepository,
            DbBackupHistoryRepository backupHistoryRepository,
            DepositService depositService,
            NewTenderService newTenderService
    ) {
        this.projectRepository = projectRepository;
        this.newTenderRepository = newTenderRepository;
        this.raBillRepository = raBillRepository;
        this.depositRepository = depositRepository;
        this.todoGoalRepository = todoGoalRepository;
        this.userRepository = userRepository;
        this.errorLogRepository = errorLogRepository;
        this.backupHistoryRepository = backupHistoryRepository;
        this.depositService = depositService;
        this.newTenderService = newTenderService;
    }

    @Transactional(readOnly = true)
    public String buildContextForUser(String username, Set<String> allowedViewPages) {
        StringBuilder sb = new StringBuilder();
        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        sb.append("Today's Date: ").append(today.format(DATE_FMT)).append("\n");
        sb.append("Logged-in User: ").append(username).append("\n");
        sb.append("Modules this user can VIEW: ").append(allowedViewPages.isEmpty() ? "NONE" : String.join(", ", allowedViewPages)).append("\n\n");

        if (canView(allowedViewPages, "PROJECTS") || canView(allowedViewPages, "DASHBOARD")) {
            appendProjectsSummary(sb);
        }
        if (canView(allowedViewPages, "NEW_TENDERS")) {
            appendNewTendersSummary(sb);
        }
        if (canView(allowedViewPages, "RA_BILLS")) {
            appendRaBillsSummary(sb);
        }
        if (canView(allowedViewPages, "DEPOSITS")) {
            appendDepositsSummary(sb);
        }
        if (canView(allowedViewPages, "DAILY_TASKS") || canView(allowedViewPages, "DASHBOARD")) {
            appendTasksSummary(sb, today);
        }
        if (canView(allowedViewPages, "USER_MANAGEMENT")) {
            appendUsersSummary(sb);
        }
        if (canView(allowedViewPages, "ERROR_LOGS")) {
            appendErrorLogsSummary(sb);
        }
        if (canView(allowedViewPages, "DB_BACKUP")) {
            appendBackupSummary(sb);
        }

        return sb.toString();
    }

    @Transactional(readOnly = true)
    public String answerBuiltIn(String question, String username, Set<String> allowedViewPages) {
        if (allowedViewPages.isEmpty()) {
            return "You currently do not have VIEW permission for any modules. Please contact your Super Administrator.";
        }
        String q = question == null ? "" : question.toLowerCase(Locale.ENGLISH);
        StringBuilder out = new StringBuilder();
        boolean matchedSpecific = false;

        if (containsAny(q, "tender", "award", "not submitted", "deadline", "submission", "emd pending", "l-2", "l-3")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "NEW_TENDERS")) {
                out.append("You do not have permission to view **New Tender** data.\n");
            } else {
                appendNewTendersReadable(out);
            }
        }
        if (containsAny(q, "deposit", "sd", "rm", "retention", "security", "liability", "dlp", "withheld", "emd", "release", "alert", "overdue")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "DEPOSITS")) {
                out.append("You do not have permission to view **Deposits** data.\n");
            } else {
                appendDepositsReadable(out);
            }
        }
        if (containsAny(q, "bill", "ra ", "rab", "gross", "net", "payment", "paid", "gst")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "RA_BILLS")) {
                out.append("You do not have permission to view **RA Bills** data.\n");
            } else {
                appendRaBillsReadable(out);
            }
        }
        if (containsAny(q, "task", "todo", "to-do", "pending work", "daily")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "DAILY_TASKS") && !canView(allowedViewPages, "DASHBOARD")) {
                out.append("You do not have permission to view **Daily Tasks** data.\n");
            } else {
                appendTasksReadable(out, LocalDate.now(ZoneId.systemDefault()));
            }
        }
        if (containsAny(q, "project", "site", "work order", "contract", "running", "completed", "status")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "PROJECTS") && !canView(allowedViewPages, "DASHBOARD")) {
                out.append("You do not have permission to view **Projects** data.\n");
            } else {
                appendProjectsReadable(out);
            }
        }
        if (containsAny(q, "user", "team", "role", "admin", "staff")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "USER_MANAGEMENT")) {
                out.append("You do not have permission to view **User Management** data.\n");
            } else {
                appendUsersReadable(out);
            }
        }
        if (containsAny(q, "error", "log", "bug", "crash", "500", "401")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "ERROR_LOGS")) {
                out.append("You do not have permission to view **System Error Logs**.\n");
            } else {
                out.append("**System Error Logs:** Total recorded entries = ").append(errorLogRepository.count()).append(".\n");
            }
        }
        if (containsAny(q, "backup", "restore", "sql", "s3")) {
            matchedSpecific = true;
            if (!canView(allowedViewPages, "DB_BACKUP")) {
                out.append("You do not have permission to view **Database Backup** history.\n");
            } else {
                appendBackupReadable(out);
            }
        }

        if (!matchedSpecific) {
            appendOverviewReadable(out, username, allowedViewPages);
        }
        return out.toString().trim();
    }

    private void appendOverviewReadable(StringBuilder out, String username, Set<String> allowed) {
        out.append("Hello **").append(username).append("**! Here is a live summary of the modules you have access to:\n\n");
        if (canView(allowed, "PROJECTS") || canView(allowed, "DASHBOARD")) {
            appendProjectsReadable(out);
            out.append("\n");
        }
        if (canView(allowed, "NEW_TENDERS")) {
            appendNewTendersReadable(out);
            out.append("\n");
        }
        if (canView(allowed, "DEPOSITS")) {
            appendDepositsReadable(out);
            out.append("\n");
        }
        if (canView(allowed, "RA_BILLS")) {
            appendRaBillsReadable(out);
            out.append("\n");
        }
        if (canView(allowed, "DAILY_TASKS") || canView(allowed, "DASHBOARD")) {
            appendTasksReadable(out, LocalDate.now(ZoneId.systemDefault()));
        }
        out.append("\nTry asking about **projects**, **new tenders**, **RA bills**, **deposits / SD-RM alerts**, or **pending tasks**.");
    }

    private void appendProjectsSummary(StringBuilder sb) {
        List<Project> activeList = projectRepository.findByArchivedToNewTenderFalseOrArchivedToNewTenderIsNull();
        long running = activeList.stream().filter(p -> !isCompleted(p.getStatus())).count();
        long completed = activeList.size() - running;
        BigDecimal totalContract = activeList.stream()
                .map(p -> p.getTenderedCost() != null ? p.getTenderedCost() : (p.getEstimatedTenderCost() != null ? p.getEstimatedTenderCost() : BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        sb.append("=== PROJECTS ===\n");
        sb.append("Total Active Projects: ").append(activeList.size())
                .append(" (Running: ").append(running)
                .append(", Completed: ").append(completed)
                .append(", Total Contract Value: ").append(formatInr(totalContract)).append(")\n");

        activeList.stream()
                .sorted(Comparator.comparing(Project::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(20)
                .forEach(p -> sb.append("- Project #").append(p.getId())
                        .append(" | Pkg: ").append(orDash(p.getPackageNo()))
                        .append(" | TenderID: ").append(orDash(p.getTenderId()))
                        .append(" | Status: ").append(orDash(p.getStatus()))
                        .append(" | Cost: ").append(formatInr(p.getTenderedCost() != null ? p.getTenderedCost() : p.getEstimatedTenderCost()))
                        .append(" | CompletedDate: ").append(formatDate(p.getCompletionDateActual()))
                        .append(" | DLP Months: ").append(p.getEffectiveDlpMonths() != null ? p.getEffectiveDlpMonths() : "-")
                        .append(" | Sites: ").append(p.getCompletedSitesCount() != null ? p.getCompletedSitesCount() : 0)
                        .append("/").append(p.getTotalSitesCount() != null ? p.getTotalSitesCount() : 0)
                        .append("\n"));
        sb.append("\n");
    }

    private void appendProjectsReadable(StringBuilder out) {
        List<Project> activeList = projectRepository.findByArchivedToNewTenderFalseOrArchivedToNewTenderIsNull();
        long running = activeList.stream().filter(p -> !isCompleted(p.getStatus())).count();
        long completed = activeList.size() - running;
        BigDecimal totalContract = activeList.stream()
                .map(p -> p.getTenderedCost() != null ? p.getTenderedCost() : (p.getEstimatedTenderCost() != null ? p.getEstimatedTenderCost() : BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        out.append("**Projects Summary:** ").append(activeList.size()).append(" project(s) — ")
                .append(running).append(" Running, ").append(completed).append(" Completed. ")
                .append("Total Contract Value: **").append(formatInr(totalContract)).append("**.\n");
        activeList.stream().limit(5).forEach(p ->
                out.append("• ").append(orDash(p.getPackageNo() != null && !p.getPackageNo().isBlank() ? p.getPackageNo() : p.getTenderId()))
                        .append(" — ").append(orDash(p.getStatus()))
                        .append(" (").append(formatInr(p.getTenderedCost() != null ? p.getTenderedCost() : p.getEstimatedTenderCost())).append(")\n"));
    }

    private void appendNewTendersSummary(StringBuilder sb) {
        List<NewTender> all = newTenderRepository.findAllByOrderByIdDesc();
        long submitted = all.stream().filter(t -> "Submitted".equalsIgnoreCase(t.getSubmissionStatus())).count();
        long awarded = all.stream().filter(t -> "Submitted".equalsIgnoreCase(t.getSubmissionStatus()) && "Awarded".equalsIgnoreCase(t.getTenderResult())).count();
        long notAwarded = all.stream().filter(t -> "Submitted".equalsIgnoreCase(t.getSubmissionStatus()) && "Not Awarded".equalsIgnoreCase(t.getTenderResult())).count();
        long notSubmitted = all.stream().filter(t -> t.getAwardedProjectId() == null && !"Submitted".equalsIgnoreCase(t.getSubmissionStatus())).count();
        double awardPct = submitted > 0 ? (awarded * 100.0) / submitted : 0.0;

        sb.append("=== NEW TENDERS ===\n");
        sb.append("Submitted: ").append(submitted)
                .append(" | Awarded: ").append(awarded)
                .append(" | Not Awarded: ").append(notAwarded)
                .append(" | Award %: ").append(String.format(Locale.ENGLISH, "%.2f%%", awardPct))
                .append(" | Not Submitted (active): ").append(notSubmitted).append("\n");

        List<Map<String, Object>> reminders = newTenderService.getSubmissionReminders(true);
        reminders.stream().limit(15).forEach(r ->
                sb.append("- Reminder: TenderID=").append(orDash(str(r.get("tenderId"))))
                        .append(" | Pkg=").append(orDash(str(r.get("packageOrNotice"))))
                        .append(" | LastDate=").append(orDash(str(r.get("lastSubmissionDatetime"))))
                        .append(" | Level=").append(orDash(str(r.get("level"))))
                        .append(" | TimeLeft=").append(orDash(str(r.get("timeLeftText")))).append("\n"));
        sb.append("\n");
    }

    private void appendNewTendersReadable(StringBuilder out) {
        List<NewTender> all = newTenderRepository.findAllByOrderByIdDesc();
        long submitted = all.stream().filter(t -> "Submitted".equalsIgnoreCase(t.getSubmissionStatus())).count();
        long awarded = all.stream().filter(t -> "Submitted".equalsIgnoreCase(t.getSubmissionStatus()) && "Awarded".equalsIgnoreCase(t.getTenderResult())).count();
        long notSubmitted = all.stream().filter(t -> t.getAwardedProjectId() == null && !"Submitted".equalsIgnoreCase(t.getSubmissionStatus())).count();
        long emdPending = all.stream().filter(t -> t.getAwardedProjectId() == null && "Not Awarded".equalsIgnoreCase(t.getTenderResult()) && "Pending".equalsIgnoreCase(t.getEmdStatus())).count();
        double awardPct = submitted > 0 ? (awarded * 100.0) / submitted : 0.0;
        out.append("**New Tender Pipeline:** ").append(submitted).append(" Submitted, ")
                .append(awarded).append(" Awarded (").append(String.format(Locale.ENGLISH, "%.1f%%", awardPct)).append("), ")
                .append(notSubmitted).append(" Not Submitted, ")
                .append(emdPending).append(" Not Awarded with Pending EMD.\n");
    }

    private void appendRaBillsSummary(StringBuilder sb) {
        List<RaBill> bills = raBillRepository.findAllByOrderByUpdatedAtDescIdDesc();
        BigDecimal grossTotal = BigDecimal.ZERO;
        BigDecimal netTotal = BigDecimal.ZERO;
        for (RaBill b : bills) {
            if (b.getGrossBillAmount() != null) grossTotal = grossTotal.add(b.getGrossBillAmount());
            else if (b.getTotalRaBillAmount() != null) grossTotal = grossTotal.add(b.getTotalRaBillAmount());
            if (b.getNetPayment() != null) netTotal = netTotal.add(b.getNetPayment());
        }
        sb.append("=== RA BILLS ===\n");
        sb.append("Total Bills: ").append(bills.size())
                .append(" | Gross Billed: ").append(formatInr(grossTotal))
                .append(" | Net Payment: ").append(formatInr(netTotal)).append("\n");
        bills.stream().limit(15).forEach(b ->
                sb.append("- ").append(orDash(b.getRaBillNumber()))
                        .append(" | Gross: ").append(formatInr(b.getGrossBillAmount() != null ? b.getGrossBillAmount() : b.getTotalRaBillAmount()))
                        .append(" | Net: ").append(formatInr(b.getNetPayment()))
                        .append(" | Status: ").append(orDash(b.getStatus()))
                        .append(" | Date: ").append(formatDate(b.getDateOfBill())).append("\n"));
        sb.append("\n");
    }

    private void appendRaBillsReadable(StringBuilder out) {
        List<RaBill> bills = raBillRepository.findAllByOrderByUpdatedAtDescIdDesc();
        BigDecimal grossTotal = BigDecimal.ZERO;
        BigDecimal netTotal = BigDecimal.ZERO;
        for (RaBill b : bills) {
            if (b.getGrossBillAmount() != null) grossTotal = grossTotal.add(b.getGrossBillAmount());
            else if (b.getTotalRaBillAmount() != null) grossTotal = grossTotal.add(b.getTotalRaBillAmount());
            if (b.getNetPayment() != null) netTotal = netTotal.add(b.getNetPayment());
        }
        out.append("**RA Bills:** ").append(bills.size()).append(" bill(s) recorded. Gross Billed: **")
                .append(formatInr(grossTotal)).append("**, Net Payment: **").append(formatInr(netTotal)).append("**.\n");
    }

    private void appendDepositsSummary(StringBuilder sb) {
        List<ProjectDeposit> all = depositRepository.findAllByOrderByProjectIdDescDepositTypeAsc().stream()
                .filter(d -> d.getAmount() != null && d.getAmount().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        BigDecimal received = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        for (ProjectDeposit d : all) {
            if ("Received".equalsIgnoreCase(d.getStatus())) received = received.add(d.getAmount());
            else pending = pending.add(d.getAmount());
        }
        List<Map<String, Object>> alerts = depositService.getActiveLiabilityAlerts();
        sb.append("=== DEPOSITS & LIABILITY ALERTS ===\n");
        sb.append("Active Deposit Rows (>₹0): ").append(all.size())
                .append(" | Received: ").append(formatInr(received))
                .append(" | Pending/Not Received: ").append(formatInr(pending))
                .append(" | Active SD/RM Alerts: ").append(alerts.size()).append("\n");
        alerts.stream().limit(15).forEach(a ->
                sb.append("- Alert: ").append(orDash(str(a.get("projectName"))))
                        .append(" | Type=").append(orDash(str(a.get("depositType"))))
                        .append(" | Amount=").append(formatInr(toBigDecimal(a.get("amount"))))
                        .append(" | Level=").append(orDash(str(a.get("alertLevel"))))
                        .append(" | EndDate=").append(orDash(str(a.get("liabilityEndDate")))).append("\n"));
        sb.append("\n");
    }

    private void appendDepositsReadable(StringBuilder out) {
        List<ProjectDeposit> all = depositRepository.findAllByOrderByProjectIdDescDepositTypeAsc().stream()
                .filter(d -> d.getAmount() != null && d.getAmount().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        BigDecimal received = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        for (ProjectDeposit d : all) {
            if ("Received".equalsIgnoreCase(d.getStatus())) received = received.add(d.getAmount());
            else pending = pending.add(d.getAmount());
        }
        List<Map<String, Object>> alerts = depositService.getActiveLiabilityAlerts();
        out.append("**Deposits (>₹0):** ").append(all.size()).append(" entries — Received: **")
                .append(formatInr(received)).append("**, Pending/Not Received: **")
                .append(formatInr(pending)).append("**, Active SD/RM Alerts: **")
                .append(alerts.size()).append("**.\n");
    }

    private void appendTasksSummary(StringBuilder sb, LocalDate today) {
        List<TodoGoal> tasks = todoGoalRepository.findActiveTodos(today);
        long pending = tasks.stream().filter(t -> !Boolean.TRUE.equals(t.getIsDone())).count();
        sb.append("=== DAILY TASKS (").append(today.format(DATE_FMT)).append(") ===\n");
        sb.append("Total Active: ").append(tasks.size()).append(" | Pending: ").append(pending).append("\n");
        tasks.stream().filter(t -> !Boolean.TRUE.equals(t.getIsDone())).limit(15).forEach(t ->
                sb.append("- [").append(t.getPriority() != null ? t.getPriority().name() : "-").append("] ").append(orDash(t.getTaskDescription())).append("\n"));
        sb.append("\n");
    }

    private void appendTasksReadable(StringBuilder out, LocalDate today) {
        List<TodoGoal> tasks = todoGoalRepository.findActiveTodos(today);
        List<TodoGoal> pendingList = tasks.stream().filter(t -> !Boolean.TRUE.equals(t.getIsDone())).toList();
        out.append("**Daily Tasks (Today):** ").append(pendingList.size()).append(" pending out of ")
                .append(tasks.size()).append(" active task(s).\n");
        pendingList.stream().limit(5).forEach(t ->
                out.append("• [").append(t.getPriority() != null ? t.getPriority().name() : "-").append("] ").append(orDash(t.getTaskDescription())).append("\n"));
    }

    private void appendUsersSummary(StringBuilder sb) {
        List<User> users = userRepository.findAll();
        long active = users.stream().filter(u -> !Boolean.FALSE.equals(u.getIsActive())).count();
        Map<String, Long> roleCounts = new LinkedHashMap<>();
        for (User u : users) {
            if (u.getRoles() != null) {
                u.getRoles().forEach(r -> roleCounts.merge(r.getName(), 1L, Long::sum));
            }
        }
        sb.append("=== USERS (COUNTS ONLY — NO PASSWORDS/EMAILS) ===\n");
        sb.append("Total Users: ").append(users.size()).append(" | Active: ").append(active)
                .append(" | Role Counts: ").append(roleCounts).append("\n\n");
    }

    private void appendUsersReadable(StringBuilder out) {
        List<User> users = userRepository.findAll();
        long active = users.stream().filter(u -> !Boolean.FALSE.equals(u.getIsActive())).count();
        out.append("**Users:** ").append(active).append(" active out of ").append(users.size()).append(" total account(s).\n");
    }

    private void appendErrorLogsSummary(StringBuilder sb) {
        sb.append("=== SYSTEM ERROR LOGS ===\n");
        sb.append("Total Logged Errors: ").append(errorLogRepository.count()).append("\n\n");
    }

    private void appendBackupSummary(StringBuilder sb) {
        List<DbBackupHistory> list = backupHistoryRepository.findAllByOrderByCreatedAtDescIdDesc();
        sb.append("=== DATABASE BACKUPS ===\n");
        sb.append("Total History Entries: ").append(list.size()).append("\n");
        if (!list.isEmpty()) {
            DbBackupHistory latest = list.get(0);
            sb.append("Latest: ").append(orDash(latest.getOperationType()))
                    .append(" | Status: ").append(orDash(latest.getStatus()))
                    .append(" | Time: ").append(formatDateTime(latest.getCreatedAt())).append("\n");
        }
        sb.append("\n");
    }

    private void appendBackupReadable(StringBuilder out) {
        List<DbBackupHistory> list = backupHistoryRepository.findAllByOrderByCreatedAtDescIdDesc();
        out.append("**Database Backups:** ").append(list.size()).append(" record(s).");
        if (!list.isEmpty()) {
            DbBackupHistory latest = list.get(0);
            out.append(" Latest: ").append(orDash(latest.getOperationType()))
                    .append(" (").append(orDash(latest.getStatus())).append(") at ")
                    .append(formatDateTime(latest.getCreatedAt())).append(".");
        }
        out.append("\n");
    }

    private boolean canView(Set<String> allowed, String key) {
        return allowed.contains(key);
    }

    private boolean isCompleted(String status) {
        if (status == null) return false;
        String lower = status.toLowerCase(Locale.ENGLISH);
        return lower.equals("completed") || lower.equals("work completed");
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private String formatInr(BigDecimal val) {
        if (val == null) return "₹0";
        NumberFormat fmt = NumberFormat.getCurrencyInstance(IN_LOCALE);
        fmt.setMaximumFractionDigits(val.stripTrailingZeros().scale() > 0 ? 2 : 0);
        return fmt.format(val);
    }

    private BigDecimal toBigDecimal(Object obj) {
        if (obj instanceof BigDecimal bd) return bd;
        if (obj instanceof Number num) return BigDecimal.valueOf(num.doubleValue());
        return BigDecimal.ZERO;
    }

    private String formatDate(LocalDate d) {
        return d != null ? d.format(DATE_FMT) : "-";
    }

    private String formatDateTime(LocalDateTime dt) {
        return dt != null ? dt.format(DT_FMT) : "-";
    }

    private String orDash(String s) {
        return (s != null && !s.isBlank()) ? s.trim() : "-";
    }

    private String str(Object o) {
        return o != null ? String.valueOf(o) : "";
    }
}
