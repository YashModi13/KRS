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
    public static final String TYPE_RM_FIRST = "RM_FIRST";
    public static final String TYPE_RM_LAST = "RM_LAST";
    public static final String TYPE_SD = "SD";
    public static final String TYPE_ADDITIONAL_SD = "ADDITIONAL_SD";
    public static final String TYPE_WITHHELD = "WITHHELD";

    public static final String STATUS_RECEIVED = "Received";
    public static final String STATUS_PENDING = "Pending";
    public static final String STATUS_NOT_RECEIVED = "Not Received";

    public static final String RELEASED = "Released";
    public static final String NOT_RELEASED = "Not Released";

    private static final BigDecimal DEFAULT_RM_PCT = new BigDecimal("2.50");
    private static final String CONDITION_AGAINST_FDR = "FDR";

    private static final List<String> DEPOSIT_TYPES = List.of(
            TYPE_EMD, TYPE_RM_FIRST, TYPE_RM_LAST, TYPE_SD, TYPE_ADDITIONAL_SD, TYPE_WITHHELD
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
        BigDecimal totalRmFromBills = BigDecimal.ZERO;
        BigDecimal totalWithheld = BigDecimal.ZERO;
        BigDecimal totalWithheldReleased = BigDecimal.ZERO;
        String billWithheldStatus = null;
        LocalDate billWithheldReleaseDate = null;

        for (RaBill bill : bills) {
            totalRmFromBills = totalRmFromBills.add(safe(bill.getRm5Percent()));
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
        syncEmdDeposit(project);

        // Sync SD from Project checkbox + release date (Req 4)
        boolean sdIsReleased = Boolean.TRUE.equals(project.getSdReleased());
        String sdDepStatus = sdIsReleased ? STATUS_RECEIVED : mapGenericReturnStatus(project.getSdReturnStatus());
        if (!sdIsReleased && STATUS_RECEIVED.equalsIgnoreCase(sdDepStatus)) {
            sdDepStatus = STATUS_PENDING;
        }
        upsertSyncedDeposit(project, TYPE_SD, safe(project.getSecurityDepositAmount()), sdDepStatus,
                sdIsReleased ? project.getSdReleaseDate() : null, true);

        // Sync Two-Part RM (Req 3)
        syncRmPartDeposits(project, totalRmFromBills);

        // Keep Additional SD row (hidden in UI if amount <= 0)
        ensureDepositRowExists(project, TYPE_ADDITIONAL_SD);

        // Sync Withheld from Project / Final RA bill
        String effWithheldStatus = resolveWithheldStatus(project.getWithheldStatus(), billWithheldStatus);
        LocalDate effWithheldDate = project.getWithheldReleaseDate() != null
                ? project.getWithheldReleaseDate()
                : billWithheldReleaseDate;
        BigDecimal displayWithheld = RELEASED.equalsIgnoreCase(effWithheldStatus) ? totalWithheld : withheldPendingAmount;
        String whDepStatus = RELEASED.equalsIgnoreCase(effWithheldStatus) ? STATUS_RECEIVED : STATUS_PENDING;
        upsertSyncedDeposit(project, TYPE_WITHHELD, displayWithheld, whDepStatus, effWithheldDate, false);
    }

    private void syncEmdDeposit(Project project) {
        // List 6 Req 4: When EMD is converted into SD, remove from EMD rows/totals so it is counted ONCE as SD
        if (Boolean.TRUE.equals(project.getEmdConvertedToSd())
                || "Converted into SD".equalsIgnoreCase(project.getEmdStatus())) {
            depositRepository.findByProjectIdAndDepositType(project.getId(), TYPE_EMD)
                    .ifPresent(existing -> {
                        existing.setAmount(BigDecimal.ZERO);
                        existing.setStatus(STATUS_RECEIVED);
                        existing.setReleaseDate(project.getEmdConversionDate());
                        existing.setRemarks("Converted into SD"
                                + (project.getEmdConversionDate() != null ? " on " + project.getEmdConversionDate() : ""));
                        depositRepository.save(existing);
                    });
            return;
        }
        if ("NA".equalsIgnoreCase(project.getEmdStatus()) && safe(project.getEmdAmt()).compareTo(BigDecimal.ZERO) == 0) {
            depositRepository.findByProjectIdAndDepositType(project.getId(), TYPE_EMD)
                    .ifPresent(existing -> {
                        existing.setAmount(BigDecimal.ZERO);
                        existing.setReleaseDate(null);
                        depositRepository.save(existing);
                    });
            return;
        }
        String emdDepStatus = mapEmdStatusToDepositStatus(project.getEmdStatus());
        upsertSyncedDeposit(project, TYPE_EMD, safe(project.getEmdAmt()), emdDepStatus, project.getEmdReleaseDate(), false);
    }

    private void syncRmPartDeposits(Project project, BigDecimal totalRmFromBills) {
        BigDecimal firstPct = project.getRmFirstPercent() != null ? project.getRmFirstPercent() : DEFAULT_RM_PCT;
        BigDecimal lastPct = project.getRmLastPercent() != null ? project.getRmLastPercent() : DEFAULT_RM_PCT;
        BigDecimal totalPct = firstPct.add(lastPct);

        BigDecimal firstAmt = project.getRmFirstAmount();
        BigDecimal lastAmt = project.getRmLastAmount();

        if (firstAmt == null) {
            if (totalPct.compareTo(BigDecimal.ZERO) > 0 && totalRmFromBills.compareTo(BigDecimal.ZERO) > 0) {
                firstAmt = totalRmFromBills.multiply(firstPct)
                        .divide(totalPct, 2, RoundingMode.HALF_UP);
            } else {
                firstAmt = BigDecimal.ZERO;
            }
        }
        if (lastAmt == null) {
            if (totalRmFromBills.compareTo(BigDecimal.ZERO) > 0) {
                lastAmt = totalRmFromBills.subtract(firstAmt);
                if (lastAmt.compareTo(BigDecimal.ZERO) < 0) {
                    lastAmt = BigDecimal.ZERO;
                }
            } else {
                lastAmt = BigDecimal.ZERO;
            }
        }

        String firstStatus = normalizeDepositStatus(project.getRmFirstStatus());
        LocalDate firstRelDate = STATUS_RECEIVED.equalsIgnoreCase(firstStatus) ? project.getRmFirstReleaseDate() : null;
        upsertSyncedDeposit(project, TYPE_RM_FIRST, safe(firstAmt), firstStatus, firstRelDate, true);

        String lastStatus = normalizeDepositStatus(project.getRmLastStatus());
        LocalDate lastRelDate = STATUS_RECEIVED.equalsIgnoreCase(lastStatus) ? project.getRmLastReleaseDate() : null;
        upsertSyncedDeposit(project, TYPE_RM_LAST, safe(lastAmt), lastStatus, lastRelDate, true);
    }

    private void upsertSyncedDeposit(
            Project project,
            String depositType,
            BigDecimal computedAmount,
            String mappedStatus,
            LocalDate mappedReleaseDate,
            boolean overwriteStatusAndDate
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
        existing.setAmount(computedAmount);

        if (overwriteStatusAndDate) {
            if (STATUS_RECEIVED.equalsIgnoreCase(mappedStatus)) {
                existing.setStatus(STATUS_RECEIVED);
                existing.setReleaseDate(mappedReleaseDate);
            } else if (STATUS_NOT_RECEIVED.equalsIgnoreCase(mappedStatus)) {
                existing.setStatus(STATUS_NOT_RECEIVED);
                existing.setReleaseDate(null);
            } else if (!STATUS_NOT_RECEIVED.equalsIgnoreCase(existing.getStatus())) {
                existing.setStatus(STATUS_PENDING);
                existing.setReleaseDate(null);
            }
            depositRepository.save(existing);
            return;
        }

        if (STATUS_RECEIVED.equalsIgnoreCase(mappedStatus)) {
            existing.setStatus(STATUS_RECEIVED);
            if (mappedReleaseDate != null) {
                existing.setReleaseDate(mappedReleaseDate);
            }
        } else if (!STATUS_NOT_RECEIVED.equalsIgnoreCase(existing.getStatus())) {
            existing.setStatus(STATUS_PENDING);
        }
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
        List<Project> projects;
        if (projectId != null) {
            projects = projectRepository.findById(projectId)
                    .filter(p -> !Boolean.TRUE.equals(p.getArchivedToNewTender()))
                    .map(List::of)
                    .orElse(List.of());
        } else {
            projects = projectRepository.findByArchivedToNewTenderFalseOrArchivedToNewTenderIsNull();
        }

        for (Project p : projects) {
            syncProjectDepositsInternal(p);
        }

        Map<Long, Project> projectMap = new HashMap<>();
        for (Project p : projects) {
            projectMap.put(p.getId(), p);
        }

        List<ProjectDeposit> allRows = projectId != null
                ? depositRepository.findByProjectId(projectId)
                : depositRepository.findAllByOrderByProjectIdDescDepositTypeAsc();

        List<Map<String, Object>> filteredRows = new ArrayList<>();
        List<Map<String, Object>> alerts = new ArrayList<>();
        BigDecimal totalReceived = BigDecimal.ZERO;
        BigDecimal totalPending = BigDecimal.ZERO;
        BigDecimal totalNotReceived = BigDecimal.ZERO;

        for (ProjectDeposit dep : allRows) {
            // Skip legacy single RM row in favor of RM_FIRST and RM_LAST
            if (TYPE_RM.equals(dep.getDepositType())) {
                continue;
            }
            Project p = projectMap.get(dep.getProject().getId());
            // Req 6: exclude projects moved back to New Tender
            if (p == null) {
                continue;
            }
            // Req 7: show only deposits with amount > 0 (do not count or alert hidden rows)
            BigDecimal amt = safe(dep.getAmount());
            if (amt.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            if (!matchesFilter(dep, depositType, status)) {
                continue;
            }
            Map<String, Object> row = buildDepositRow(dep, p);
            filteredRows.add(row);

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
        return getActiveLiabilityAlerts(ZoneId.systemDefault());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getActiveLiabilityAlerts(ZoneId userZone) {
        ZoneId effectiveZone = userZone != null ? userZone : ZoneId.systemDefault();
        List<Project> projects = projectRepository.findByArchivedToNewTenderFalseOrArchivedToNewTenderIsNull();
        List<ProjectDeposit> deposits = depositRepository.findAllByOrderByProjectIdDescDepositTypeAsc();

        Map<Long, Project> projectMap = new HashMap<>();
        for (Project p : projects) {
            projectMap.put(p.getId(), p);
        }

        List<Map<String, Object>> alerts = new ArrayList<>();
        for (ProjectDeposit dep : deposits) {
            String dtype = dep.getDepositType();
            if (!TYPE_SD.equals(dtype) && !TYPE_RM_FIRST.equals(dtype) && !TYPE_RM_LAST.equals(dtype)) {
                continue;
            }
            // Req 7: skip rows with amount <= 0
            if (safe(dep.getAmount()).compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            Project p = projectMap.get(dep.getProject().getId());
            if (p == null) {
                continue;
            }
            Map<String, Object> row = buildDepositRow(dep, p, effectiveZone);
            if (isAlertActive(row)) {
                alerts.add(row);
            }
        }

        alerts.sort(Comparator.comparingLong(r -> ((Number) r.getOrDefault("daysRemaining", 99999L)).longValue()));
        return alerts;
    }

    /**
     * OOM-safe bounded liability alerts loader for AI queries at very large table sizes.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getActiveLiabilityAlertsBounded(ZoneId userZone, int maxResults) {
        ZoneId effectiveZone = userZone != null ? userZone : ZoneId.systemDefault();
        int scanCap = Math.min(Math.max(maxResults * 10, 50), 250);
        List<ProjectDeposit> candidates = depositRepository.findOpenSdRmAlertCandidatesBounded(
                org.springframework.data.domain.PageRequest.of(0, scanCap)
        );
        List<Map<String, Object>> alerts = new ArrayList<>();
        for (ProjectDeposit dep : candidates) {
            Project p = dep.getProject();
            if (p == null) {
                continue;
            }
            Map<String, Object> row = buildDepositRow(dep, p, effectiveZone);
            if (isAlertActive(row)) {
                alerts.add(row);
            }
        }
        alerts.sort(Comparator.comparingLong(r -> ((Number) r.getOrDefault("daysRemaining", 99999L)).longValue()));
        return alerts.size() > maxResults ? alerts.subList(0, maxResults) : alerts;
    }

    @Transactional
    public Map<String, Object> updateDeposit(Long projectId, Map<String, Object> payload) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found."));

        String depositType = String.valueOf(payload.getOrDefault("depositType", "")).trim().toUpperCase();
        if (!DEPOSIT_TYPES.contains(depositType)) {
            throw new IllegalArgumentException("Invalid deposit type: " + depositType);
        }

        String status = normalizeDepositStatus(String.valueOf(payload.getOrDefault("status", STATUS_PENDING)));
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
        if (amount != null && (TYPE_ADDITIONAL_SD.equals(depositType) || TYPE_RM_FIRST.equals(depositType) || TYPE_RM_LAST.equals(depositType))) {
            dep.setAmount(amount);
        }
        depositRepository.save(dep);

        // Bidirectional sync back to Project
        syncBackToProject(project, depositType, status, dep.getReleaseDate(), amount);
        projectRepository.save(project);

        return buildDepositRow(dep, project);
    }

    private void syncBackToProject(Project project, String depositType, String status, LocalDate releaseDate, BigDecimal amount) {
        boolean isReceived = STATUS_RECEIVED.equalsIgnoreCase(status);
        if (TYPE_EMD.equals(depositType)) {
            project.setEmdStatus(isReceived ? RELEASED : STATUS_PENDING);
            project.setEmdReleaseDate(isReceived ? releaseDate : null);
            project.setEmdReturnStatus(isReceived ? RELEASED : status);
        } else if (TYPE_WITHHELD.equals(depositType)) {
            project.setWithheldStatus(isReceived ? RELEASED : NOT_RELEASED);
            project.setWithheldReleaseDate(isReceived ? releaseDate : null);
        } else if (TYPE_SD.equals(depositType)) {
            project.setSdReleased(isReceived);
            project.setSdReleaseDate(isReceived ? releaseDate : null);
            project.setSdReturnStatus(isReceived ? RELEASED : status);
        } else if (TYPE_RM_FIRST.equals(depositType)) {
            project.setRmFirstStatus(status);
            project.setRmFirstReleaseDate(isReceived ? releaseDate : null);
            if (amount != null) {
                project.setRmFirstAmount(amount);
            }
            updateCombinedRmReturnStatus(project);
        } else if (TYPE_RM_LAST.equals(depositType)) {
            project.setRmLastStatus(status);
            project.setRmLastReleaseDate(isReceived ? releaseDate : null);
            if (amount != null) {
                project.setRmLastAmount(amount);
            }
            updateCombinedRmReturnStatus(project);
        }
    }

    private void updateCombinedRmReturnStatus(Project project) {
        boolean firstDone = STATUS_RECEIVED.equalsIgnoreCase(project.getRmFirstStatus());
        boolean lastDone = STATUS_RECEIVED.equalsIgnoreCase(project.getRmLastStatus());
        if (firstDone && lastDone) {
            project.setSdRmRabReturnStatus(RELEASED);
        } else if (firstDone) {
            project.setSdRmRabReturnStatus("First RM Released");
        } else if (lastDone) {
            project.setSdRmRabReturnStatus("Last RM Released");
        } else {
            project.setSdRmRabReturnStatus(STATUS_PENDING);
        }
    }

    private Map<String, Object> buildDepositRow(ProjectDeposit dep, Project p) {
        return buildDepositRow(dep, p, ZoneId.systemDefault());
    }

    private Map<String, Object> buildDepositRow(ProjectDeposit dep, Project p, ZoneId userZone) {
        ZoneId effectiveZone = userZone != null ? userZone : ZoneId.systemDefault();
        Map<String, Object> row = new LinkedHashMap<>();
        String projectName = resolveProjectName(p);
        String dtype = dep.getDepositType();
        LocalDate dueDate = resolveDueDateForDeposit(dtype, p);
        boolean tracksDueDate = TYPE_SD.equals(dtype) || TYPE_RM_FIRST.equals(dtype) || TYPE_RM_LAST.equals(dtype);
        String timeRemainingText = tracksDueDate ? formatTimeRemaining(dueDate, dtype, effectiveZone) : "—";
        long daysRemaining = dueDate != null ? ChronoUnit.DAYS.between(LocalDate.now(effectiveZone), dueDate) : 99999L;
        String alertLevel = resolveAlertLevel(tracksDueDate, dep.getStatus(), dep.getReleaseDate(), dueDate, daysRemaining);

        row.put("id", dep.getId());
        row.put("projectId", p.getId());
        row.put("tenderId", p.getTenderId());
        row.put("packageNo", p.getPackageNo());
        row.put("projectName", projectName);
        row.put("depositType", dtype);
        row.put("amount", safe(dep.getAmount()));
        row.put("status", dep.getStatus());
        row.put("releaseDate", dep.getReleaseDate());
        row.put("remarks", dep.getRemarks());
        row.put("completionDateActual", p.getCompletionDateActual());
        Integer dlpMonths = p.getEffectiveDlpMonths();
        row.put("liabilityPeriodMonths", dlpMonths);
        row.put("liabilityPeriodYears", p.getLiabilityPeriodYears());
        row.put("liabilityEndDate", dueDate);
        row.put("timeRemainingText", timeRemainingText);
        row.put("daysRemaining", daysRemaining);
        row.put("alertLevel", alertLevel);
        row.put("rmPercent", resolveRmPercentForRow(dtype, p));
        row.put("releaseCondition", resolveReleaseConditionForRow(dtype, p));
        // List 6: expose SD mode / BG MM metadata (MM FDR is kept separate and NEVER added to SD amount)
        if (TYPE_SD.equals(dtype)) {
            row.put("sdMode", p.getSdMode());
            row.put("sdRefNo", p.getSdRefNo() != null ? p.getSdRefNo() : p.getSdFdrNo());
            row.put("sdBankName", p.getSdBankName());
            row.put("sdBgType", p.getSdBgType());
            row.put("sdBgAmount", p.getSdBgAmount());
            row.put("sdMmPercent", p.getSdMmPercent());
            row.put("sdMmFdrAmount", p.getSdMmFdrAmount());
            row.put("sdMmFdrNo", p.getSdMmFdrNo());
            row.put("sdMmFdrDate", p.getSdMmFdrDate());
            row.put("emdConvertedToSd", Boolean.TRUE.equals(p.getEmdConvertedToSd()));
            row.put("emdConversionDate", p.getEmdConversionDate());
            row.put("dlpCalculatedFrom", p.getDlpCalculatedFrom());
        }
        return row;
    }

    private LocalDate resolveDueDateForDeposit(String depositType, Project p) {
        if (TYPE_RM_FIRST.equals(depositType)) {
            return p.getRmFirstDueDate();
        }
        if (TYPE_RM_LAST.equals(depositType)) {
            String cond = p.getRmLastReleaseCondition() != null ? p.getRmLastReleaseCondition() : "";
            if (cond.toUpperCase().contains(CONDITION_AGAINST_FDR) && p.getRmLastDueDate() != null) {
                return p.getRmLastDueDate();
            }
            return calculateLiabilityEndDateMonths(p.getDlpBaseDate(), p.getEffectiveDlpMonths());
        }
        if (TYPE_SD.equals(depositType)) {
            return calculateLiabilityEndDateMonths(p.getDlpBaseDate(), p.getEffectiveDlpMonths());
        }
        return null;
    }

    private BigDecimal resolveRmPercentForRow(String depositType, Project p) {
        if (TYPE_RM_FIRST.equals(depositType)) {
            return p.getRmFirstPercent() != null ? p.getRmFirstPercent() : DEFAULT_RM_PCT;
        }
        if (TYPE_RM_LAST.equals(depositType)) {
            return p.getRmLastPercent() != null ? p.getRmLastPercent() : DEFAULT_RM_PCT;
        }
        return null;
    }

    private String resolveReleaseConditionForRow(String depositType, Project p) {
        if (TYPE_RM_FIRST.equals(depositType)) {
            return p.getRmFirstReleaseCondition();
        }
        if (TYPE_RM_LAST.equals(depositType)) {
            return p.getRmLastReleaseCondition();
        }
        return null;
    }

    public static LocalDate calculateLiabilityEndDateMonths(LocalDate completionDate, Integer months) {
        if (completionDate == null || months == null || months <= 0) {
            return null;
        }
        return completionDate.plusMonths(months);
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
        return formatTimeRemaining(endDate, TYPE_SD);
    }

    public static String formatTimeRemaining(LocalDate endDate, String depositType) {
        return formatTimeRemaining(endDate, depositType, ZoneId.systemDefault());
    }

    public static String formatTimeRemaining(LocalDate endDate, String depositType, ZoneId userZone) {
        if (endDate == null) {
            return TYPE_RM_FIRST.equals(depositType) ? "Due date not set" : "Liability period not set";
        }
        LocalDate today = LocalDate.now(userZone != null ? userZone : ZoneId.systemDefault());
        if (!today.isBefore(endDate)) {
            return TYPE_RM_FIRST.equals(depositType) ? "Due for Release" : "Liability Period Completed";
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
            boolean tracksDueDate,
            String status,
            LocalDate releaseDate,
            LocalDate dueDate,
            long daysRemaining
    ) {
        if (!tracksDueDate || dueDate == null) {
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

    private String normalizeDepositStatus(String status) {
        if (status == null || status.isBlank()) {
            return STATUS_PENDING;
        }
        String trimmed = status.trim();
        if (STATUS_RECEIVED.equalsIgnoreCase(trimmed) || RELEASED.equalsIgnoreCase(trimmed)) {
            return STATUS_RECEIVED;
        }
        if (STATUS_NOT_RECEIVED.equalsIgnoreCase(trimmed)) {
            return STATUS_NOT_RECEIVED;
        }
        return STATUS_PENDING;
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
