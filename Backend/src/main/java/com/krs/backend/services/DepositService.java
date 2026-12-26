package com.krs.backend.services;

import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectDeposit;
import com.krs.backend.models.RaBill;
import com.krs.backend.repositories.ProjectDepositRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.repositories.RaBillRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class DepositService {

    public static final String TYPE_EMD = "EMD";
    public static final String TYPE_RM = "RM";
    public static final String TYPE_SD = "SD";
    public static final String TYPE_ADDITIONAL_SD = "ADDITIONAL_SD";
    public static final String TYPE_WITHHELD = "WITHHELD";

    public static final String STATUS_RECEIVED = "Received";
    public static final String STATUS_PENDING = "Pending";
    public static final String STATUS_NOT_RECEIVED = "Not Received";

    public static final String RELEASED = "Released";
    public static final String NOT_RELEASED = "Not Released";

    private static final List<String> DEPOSIT_TYPES = List.of(
            TYPE_EMD, TYPE_RM, TYPE_SD, TYPE_ADDITIONAL_SD, TYPE_WITHHELD
    );

    private final ProjectDepositRepository depositRepository;
    private final ProjectRepository projectRepository;
    private final RaBillRepository raBillRepository;

    @Value("${app.messages.validation.deposit-release-date-required:Date of Release is required when Deposit Status is Received.}")
    private String releaseDateRequiredMsg;

    public DepositService(
            ProjectDepositRepository depositRepository,
            ProjectRepository projectRepository,
            RaBillRepository raBillRepository
    ) {
        this.depositRepository = depositRepository;
        this.projectRepository = projectRepository;
        this.raBillRepository = raBillRepository;
    }

    @Transactional
    public void syncFromProject(Project project) {
        syncProjectDepositsInternal(project);
    }

    private void syncProjectDepositsInternal(Project project) {
        if (project == null || project.getId() == null) {
            return;
        }
        List<RaBill> bills = raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(project.getId());
        BigDecimal totalRm = BigDecimal.ZERO;
        BigDecimal totalWithheld = BigDecimal.ZERO;
        BigDecimal totalWithheldReleased = BigDecimal.ZERO;
        String billWithheldStatus = null;
        LocalDate billWithheldReleaseDate = null;

        for (RaBill bill : bills) {
            totalRm = totalRm.add(safe(bill.getRm5Percent()));
            totalWithheld = totalWithheld.add(safe(bill.getWithheldAmount()));
            totalWithheldReleased = totalWithheldReleased.add(safe(bill.getWithheldRelease()));
            if (Boolean.TRUE.equals(bill.getIsFinalBill()) || bill.getWithheldStatus() != null) {
                billWithheldStatus = bill.getWithheldStatus();
                billWithheldReleaseDate = bill.getWithheldReleaseDate();
            }
        }
        BigDecimal withheldPendingAmount = totalWithheld.subtract(totalWithheldReleased);
        if (withheldPendingAmount.compareTo(BigDecimal.ZERO) < 0) {
            withheldPendingAmount = BigDecimal.ZERO;
        }

        // Sync EMD from Project (preserve Not Received if set manually in Deposits tab)
        if ("NA".equalsIgnoreCase(project.getEmdStatus()) && safe(project.getEmdAmt()).compareTo(BigDecimal.ZERO) == 0) {
            depositRepository.findByProjectIdAndDepositType(project.getId(), TYPE_EMD)
                    .ifPresent(existing -> {
                        existing.setAmount(BigDecimal.ZERO);
                        existing.setReleaseDate(null);
                        depositRepository.save(existing);
                    });
        } else {
            String emdDepStatus = mapEmdStatusToDepositStatus(project.getEmdStatus());
            upsertSyncedDeposit(project, TYPE_EMD, safe(project.getEmdAmt()), emdDepStatus, project.getEmdReleaseDate());
        }

        // Sync SD from Project
        String sdDepStatus = mapGenericReturnStatus(project.getSdReturnStatus());
        upsertSyncedDeposit(project, TYPE_SD, safe(project.getSecurityDepositAmount()), sdDepStatus, null);

        // Sync RM from RA bills (do not override manually Received status)
        String rmFallbackStatus = mapGenericReturnStatus(project.getSdRmRabReturnStatus());
        upsertSyncedDeposit(project, TYPE_RM, totalRm, rmFallbackStatus, null);

        // Ensure Additional SD row exists when queried or keep manual amount
        ensureDepositRowExists(project, TYPE_ADDITIONAL_SD);

        // Sync Withheld from Project / Final RA bill
        String effWithheldStatus = resolveWithheldStatus(project.getWithheldStatus(), billWithheldStatus);
        LocalDate effWithheldDate = project.getWithheldReleaseDate() != null
                ? project.getWithheldReleaseDate()
                : billWithheldReleaseDate;
        BigDecimal displayWithheld = RELEASED.equalsIgnoreCase(effWithheldStatus) ? totalWithheld : withheldPendingAmount;
        String whDepStatus = RELEASED.equalsIgnoreCase(effWithheldStatus) ? STATUS_RECEIVED : STATUS_PENDING;
        upsertSyncedDeposit(project, TYPE_WITHHELD, displayWithheld, whDepStatus, effWithheldDate);
    }

    private void upsertSyncedDeposit(
            Project project,
            String depositType,
            BigDecimal computedAmount,
            String mappedStatus,
            LocalDate mappedReleaseDate
    ) {
        Optional<ProjectDeposit> opt = depositRepository.findByProjectIdAndDepositType(project.getId(), depositType);
        if (opt.isEmpty()) {
            ProjectDeposit created = ProjectDeposit.builder()
                    .project(project)
                    .depositType(depositType)
                    .amount(computedAmount)
                    .status(mappedStatus != null ? mappedStatus : STATUS_PENDING)
                    .releaseDate(mappedReleaseDate)
                    .build();
            depositRepository.save(created);
            return;
        }
        ProjectDeposit existing = opt.get();
        if (TYPE_EMD.equals(depositType) || TYPE_WITHHELD.equals(depositType)) {
            existing.setAmount(computedAmount);
            if (STATUS_RECEIVED.equalsIgnoreCase(mappedStatus)) {
                existing.setStatus(STATUS_RECEIVED);
                if (mappedReleaseDate != null) {
                    existing.setReleaseDate(mappedReleaseDate);
                }
            } else if (!STATUS_NOT_RECEIVED.equalsIgnoreCase(existing.getStatus())) {
                // Preserve manually marked "Not Received" status on refresh
                existing.setStatus(STATUS_PENDING);
            }
            depositRepository.save(existing);
            return;
        }
        // SD / RM: keep user-updated status & release date intact, refresh computed amount
        existing.setAmount(computedAmount);
        depositRepository.save(existing);
    }

    private void ensureDepositRowExists(Project project, String depositType) {
        if (depositRepository.findByProjectIdAndDepositType(project.getId(), depositType).isEmpty()) {
            ProjectDeposit created = ProjectDeposit.builder()
                    .project(project)
                    .depositType(depositType)
                    .amount(BigDecimal.ZERO)
                    .status(STATUS_PENDING)
                    .build();
            depositRepository.save(created);
        }
    }

    @Transactional
    public Map<String, Object> getAllDeposits(Long projectId, String depositType, String status) {
        List<Project> projects = projectId != null
                ? projectRepository.findById(projectId).map(List::of).orElse(List.of())
                : projectRepository.findAll();

        for (Project p : projects) {
            syncProjectDepositsInternal(p);
        }

        List<ProjectDeposit> allRows = projectId != null
                ? depositRepository.findByProjectId(projectId)
                : depositRepository.findAllByOrderByProjectIdDescDepositTypeAsc();

        Map<Long, Project> projectMap = new HashMap<>();
        for (Project p : projects) {
            projectMap.put(p.getId(), p);
        }

        List<Map<String, Object>> filteredRows = new ArrayList<>();
        List<Map<String, Object>> alerts = new ArrayList<>();
        BigDecimal totalReceived = BigDecimal.ZERO;
        BigDecimal totalPending = BigDecimal.ZERO;
        BigDecimal totalNotReceived = BigDecimal.ZERO;

        for (ProjectDeposit dep : allRows) {
            Project p = projectMap.getOrDefault(dep.getProject().getId(), dep.getProject());
            if (!matchesFilter(dep, depositType, status)) {
                continue;
            }
            Map<String, Object> row = buildDepositRow(dep, p);
            filteredRows.add(row);

            BigDecimal amt = safe(dep.getAmount());
            if (STATUS_RECEIVED.equalsIgnoreCase(dep.getStatus())) {
                totalReceived = totalReceived.add(amt);
            } else if (STATUS_NOT_RECEIVED.equalsIgnoreCase(dep.getStatus())) {
                totalNotReceived = totalNotReceived.add(amt);
            } else {
                totalPending = totalPending.add(amt);
            }

            if (isAlertActive(row)) {
                alerts.add(row);
            }
        }

        filteredRows.sort(Comparator
                .comparing((Map<String, Object> r) -> String.valueOf(r.get("projectName")), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(r -> DEPOSIT_TYPES.indexOf(String.valueOf(r.get("depositType")))));

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", filteredRows);
        response.put("totalReceived", totalReceived);
        response.put("totalPending", totalPending);
        response.put("totalNotReceived", totalNotReceived);
        response.put("alerts", alerts);
        return response;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getActiveLiabilityAlerts() {
        List<Project> projects = projectRepository.findAll();
        List<ProjectDeposit> deposits = depositRepository.findAllByOrderByProjectIdDescDepositTypeAsc();

        Map<Long, Project> projectMap = new HashMap<>();
        for (Project p : projects) {
            projectMap.put(p.getId(), p);
        }

        List<Map<String, Object>> alerts = new ArrayList<>();
        for (ProjectDeposit dep : deposits) {
            if (!TYPE_SD.equals(dep.getDepositType()) && !TYPE_RM.equals(dep.getDepositType())) {
                continue;
            }
            Project p = projectMap.get(dep.getProject().getId());
            if (p == null) {
                continue;
            }
            Map<String, Object> row = buildDepositRow(dep, p);
            if (isAlertActive(row)) {
                alerts.add(row);
            }
        }

        alerts.sort(Comparator.comparingLong(r -> ((Number) r.getOrDefault("daysRemaining", 99999L)).longValue()));
        return alerts;
    }

    @Transactional
    public Map<String, Object> updateDeposit(Long projectId, Map<String, Object> payload) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found."));

        String depositType = String.valueOf(payload.getOrDefault("depositType", "")).trim().toUpperCase();
        if (!DEPOSIT_TYPES.contains(depositType)) {
            throw new IllegalArgumentException("Invalid deposit type: " + depositType);
        }

        String status = String.valueOf(payload.getOrDefault("status", STATUS_PENDING)).trim();
        LocalDate releaseDate = parseDate(payload.get("releaseDate"));
        BigDecimal amount = parseDecimal(payload.get("amount"));
        String remarks = payload.get("remarks") != null ? String.valueOf(payload.get("remarks")) : null;

        if (STATUS_RECEIVED.equalsIgnoreCase(status) && releaseDate == null) {
            throw new IllegalArgumentException(releaseDateRequiredMsg);
        }

        ProjectDeposit dep = depositRepository.findByProjectIdAndDepositType(projectId, depositType)
                .orElseGet(() -> ProjectDeposit.builder()
                        .project(project)
                        .depositType(depositType)
                        .build());

        dep.setStatus(status);
        dep.setReleaseDate(STATUS_RECEIVED.equalsIgnoreCase(status) ? releaseDate : null);
        dep.setRemarks(remarks);
        if (TYPE_ADDITIONAL_SD.equals(depositType) && amount != null) {
            dep.setAmount(amount);
        }
        depositRepository.save(dep);

        // Bidirectional sync back to Project
        syncBackToProject(project, depositType, status, dep.getReleaseDate());
        projectRepository.save(project);

        return buildDepositRow(dep, project);
    }

    private void syncBackToProject(Project project, String depositType, String status, LocalDate releaseDate) {
        boolean isReceived = STATUS_RECEIVED.equalsIgnoreCase(status);
        if (TYPE_EMD.equals(depositType)) {
            project.setEmdStatus(isReceived ? RELEASED : STATUS_PENDING);
            project.setEmdReleaseDate(isReceived ? releaseDate : null);
            project.setEmdReturnStatus(isReceived ? RELEASED : status);
        } else if (TYPE_WITHHELD.equals(depositType)) {
            project.setWithheldStatus(isReceived ? RELEASED : NOT_RELEASED);
            project.setWithheldReleaseDate(isReceived ? releaseDate : null);
        } else if (TYPE_SD.equals(depositType)) {
            project.setSdReturnStatus(isReceived ? RELEASED : status);
        } else if (TYPE_RM.equals(depositType)) {
            project.setSdRmRabReturnStatus(isReceived ? RELEASED : status);
        }
    }

    private Map<String, Object> buildDepositRow(ProjectDeposit dep, Project p) {
        Map<String, Object> row = new LinkedHashMap<>();
        String projectName = resolveProjectName(p);
        boolean isLiabilityType = TYPE_SD.equals(dep.getDepositType()) || TYPE_RM.equals(dep.getDepositType());
        LocalDate endDate = isLiabilityType ? calculateLiabilityEndDate(p.getCompletionDateActual(), p.getLiabilityPeriodYears()) : null;
        String timeRemainingText = isLiabilityType ? formatTimeRemaining(endDate) : "—";
        long daysRemaining = endDate != null ? ChronoUnit.DAYS.between(LocalDate.now(ZoneId.systemDefault()), endDate) : 99999L;
        String alertLevel = resolveAlertLevel(isLiabilityType, dep.getStatus(), dep.getReleaseDate(), endDate, daysRemaining);

        row.put("id", dep.getId());
        row.put("projectId", p.getId());
        row.put("tenderId", p.getTenderId());
        row.put("packageNo", p.getPackageNo());
        row.put("projectName", projectName);
        row.put("depositType", dep.getDepositType());
        row.put("amount", safe(dep.getAmount()));
        row.put("status", dep.getStatus());
        row.put("releaseDate", dep.getReleaseDate());
        row.put("remarks", dep.getRemarks());
        row.put("completionDateActual", p.getCompletionDateActual());
        row.put("liabilityPeriodYears", p.getLiabilityPeriodYears());
        row.put("liabilityEndDate", endDate);
        row.put("timeRemainingText", timeRemainingText);
        row.put("daysRemaining", daysRemaining);
        row.put("alertLevel", alertLevel);
        return row;
    }

    public static LocalDate calculateLiabilityEndDate(LocalDate completionDate, BigDecimal yearsDecimal) {
        if (completionDate == null || yearsDecimal == null || yearsDecimal.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        int wholeYears = yearsDecimal.intValue();
        BigDecimal fractional = yearsDecimal.subtract(BigDecimal.valueOf(wholeYears));
        int extraMonths = fractional.multiply(BigDecimal.valueOf(12)).setScale(0, RoundingMode.HALF_UP).intValue();
        return completionDate.plusYears(wholeYears).plusMonths(extraMonths);
    }

    public static String formatTimeRemaining(LocalDate endDate) {
        if (endDate == null) {
            return "Liability period not set";
        }
        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        if (!today.isBefore(endDate)) {
            return "Liability Period Completed";
        }
        Period period = Period.between(today, endDate);
        List<String> parts = new ArrayList<>();
        if (period.getYears() > 0) {
            parts.add(period.getYears() + (period.getYears() == 1 ? " year" : " years"));
        }
        if (period.getMonths() > 0) {
            parts.add(period.getMonths() + (period.getMonths() == 1 ? " month" : " months"));
        }
        if (period.getDays() > 0 || parts.isEmpty()) {
            parts.add(period.getDays() + (period.getDays() == 1 ? " day" : " days"));
        }
        return String.join(" ", parts) + " left";
    }

    private String resolveAlertLevel(
            boolean isLiabilityType,
            String status,
            LocalDate releaseDate,
            LocalDate endDate,
            long daysRemaining
    ) {
        if (!isLiabilityType || endDate == null) {
            return "NONE";
        }
        if (STATUS_RECEIVED.equalsIgnoreCase(status) && releaseDate != null) {
            return "NONE";
        }
        if (daysRemaining <= -30) {
            return "OVERDUE";
        }
        if (daysRemaining <= 0) {
            return "DUE";
        }
        if (daysRemaining <= 30) {
            return "UPCOMING_30";
        }
        if (daysRemaining <= 60) {
            return "UPCOMING_60";
        }
        return "NONE";
    }

    private boolean isAlertActive(Map<String, Object> row) {
        return !"NONE".equals(row.get("alertLevel"));
    }

    private boolean matchesFilter(ProjectDeposit dep, String depositType, String status) {
        if (depositType != null && !depositType.isBlank() && !"ALL".equalsIgnoreCase(depositType)
                && !depositType.equalsIgnoreCase(dep.getDepositType())) {
            return false;
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)
                && !status.equalsIgnoreCase(dep.getStatus())) {
            return false;
        }
        return true;
    }

    private String mapEmdStatusToDepositStatus(String emdStatus) {
        if (emdStatus != null && RELEASED.equalsIgnoreCase(emdStatus.trim())) {
            return STATUS_RECEIVED;
        }
        return STATUS_PENDING;
    }

    private String mapGenericReturnStatus(String status) {
        if (status == null) {
            return STATUS_PENDING;
        }
        String normalized = status.trim().toLowerCase();
        if (normalized.contains("received") || normalized.contains("released") || normalized.equals("return")) {
            return STATUS_RECEIVED;
        }
        if (normalized.contains("not received")) {
            return STATUS_NOT_RECEIVED;
        }
        return STATUS_PENDING;
    }

    private String resolveWithheldStatus(String projectStatus, String billStatus) {
        if (projectStatus != null && RELEASED.equalsIgnoreCase(projectStatus.trim())) {
            return RELEASED;
        }
        if (billStatus != null && RELEASED.equalsIgnoreCase(billStatus.trim())) {
            return RELEASED;
        }
        return NOT_RELEASED;
    }

    private String resolveProjectName(Project p) {
        if (p.getPackageNo() != null && !p.getPackageNo().isBlank()) {
            return p.getPackageNo().trim();
        }
        if (p.getNoticeNo() != null && !p.getNoticeNo().isBlank()) {
            return p.getNoticeNo().trim();
        }
        if (p.getNameOfWork() != null && !p.getNameOfWork().isBlank()) {
            String name = p.getNameOfWork().trim();
            return name.length() > 60 ? name.substring(0, 57) + "..." : name;
        }
        return "Tender #" + p.getTenderId();
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private LocalDate parseDate(Object raw) {
        if (raw == null) {
            return null;
        }
        String str = String.valueOf(raw).trim();
        if (str.isEmpty() || "null".equalsIgnoreCase(str)) {
            return null;
        }
        return LocalDate.parse(str.substring(0, Math.min(10, str.length())));
    }

    private BigDecimal parseDecimal(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof BigDecimal bd) {
            return bd;
        }
        if (raw instanceof Number num) {
            return BigDecimal.valueOf(num.doubleValue());
        }
        String str = String.valueOf(raw).trim().replace(",", "");
        if (str.isEmpty() || "null".equalsIgnoreCase(str)) {
            return null;
        }
        return new BigDecimal(str);
    }
}
