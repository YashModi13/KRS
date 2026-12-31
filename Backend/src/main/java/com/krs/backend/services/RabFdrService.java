package com.krs.backend.services;

import com.krs.backend.models.DepartmentRabFdrRule;
import com.krs.backend.models.Project;
import com.krs.backend.models.RaBill;
import com.krs.backend.models.RabFdr;
import com.krs.backend.repositories.DepartmentRabFdrRuleRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.repositories.RaBillRepository;
import com.krs.backend.repositories.RabFdrRepository;
import com.krs.backend.utils.AppTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class RabFdrService {

    public static final String STATUS_PENDING = "Pending";
    public static final String STATUS_SUBMITTED = "Submitted";
    public static final String STATUS_RELEASED = "Released";

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal DEFAULT_PCT = new BigDecimal("5.00");

    private final RabFdrRepository rabFdrRepository;
    private final DepartmentRabFdrRuleRepository ruleRepository;
    private final ProjectRepository projectRepository;
    private final RaBillRepository raBillRepository;
    private final DepartmentMasterService departmentMasterService;

    public RabFdrService(
            RabFdrRepository rabFdrRepository,
            DepartmentRabFdrRuleRepository ruleRepository,
            ProjectRepository projectRepository,
            RaBillRepository raBillRepository,
            DepartmentMasterService departmentMasterService
    ) {
        this.rabFdrRepository = rabFdrRepository;
        this.ruleRepository = ruleRepository;
        this.projectRepository = projectRepository;
        this.raBillRepository = raBillRepository;
        this.departmentMasterService = departmentMasterService;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAllWithSummary(Long projectId) {
        List<RabFdr> rows = projectId != null
                ? rabFdrRepository.findByProjectIdWithProject(projectId)
                : rabFdrRepository.findAllWithProject();

        Map<String, String> deptNames = departmentMasterService.getAllDepartmentMasters().stream()
                .filter(d -> d != null && d.getId() != null && d.getName() != null)
                .collect(Collectors.toMap(d -> d.getId().toString(), d -> d.getName(), (a, b) -> a));

        LocalDate today = AppTime.today();
        BigDecimal submittedAmt = BigDecimal.ZERO;
        BigDecimal pendingReleaseAmt = BigDecimal.ZERO;
        BigDecimal releasedAmt = BigDecimal.ZERO;
        BigDecimal upcomingAmt = BigDecimal.ZERO;
        BigDecimal overdueAmt = BigDecimal.ZERO;
        int submittedCount = 0;
        int pendingReleaseCount = 0;
        int releasedCount = 0;
        int upcomingCount = 0;
        int overdueCount = 0;

        List<Map<String, Object>> dtoList = new ArrayList<>();
        for (RabFdr fdr : rows) {
            Project p = fdr.getProject();
            if (p != null && Boolean.TRUE.equals(p.getArchivedToNewTender())) {
                continue;
            }
            BigDecimal amt = safe(fdr.getFdrAmount());
            String status = fdr.getStatus() != null ? fdr.getStatus() : STATUS_PENDING;
            long daysLeft = fdr.getReleaseDueDate() != null
                    ? ChronoUnit.DAYS.between(today, fdr.getReleaseDueDate())
                    : 99999L;

            String alertStatus = "NONE";
            if (STATUS_RELEASED.equalsIgnoreCase(status)) {
                releasedAmt = releasedAmt.add(amt);
                releasedCount++;
            } else {
                pendingReleaseAmt = pendingReleaseAmt.add(amt);
                pendingReleaseCount++;
                if (STATUS_SUBMITTED.equalsIgnoreCase(status)) {
                    submittedAmt = submittedAmt.add(amt);
                    submittedCount++;
                }
                if (fdr.getReleaseDueDate() != null) {
                    if (daysLeft < 0) {
                        overdueAmt = overdueAmt.add(amt);
                        overdueCount++;
                        alertStatus = "OVERDUE";
                    } else if (daysLeft <= 30) {
                        upcomingAmt = upcomingAmt.add(amt);
                        upcomingCount++;
                        alertStatus = "UPCOMING";
                    }
                }
            }

            dtoList.add(toDto(fdr, deptNames, daysLeft, alertStatus));
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalCount", dtoList.size());
        summary.put("submittedAmount", submittedAmt);
        summary.put("submittedCount", submittedCount);
        summary.put("pendingReleaseAmount", pendingReleaseAmt);
        summary.put("pendingReleaseCount", pendingReleaseCount);
        summary.put("releasedAmount", releasedAmt);
        summary.put("releasedCount", releasedCount);
        summary.put("upcomingAmount", upcomingAmt);
        summary.put("upcomingCount", upcomingCount);
        summary.put("overdueAmount", overdueAmt);
        summary.put("overdueCount", overdueCount);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", dtoList);
        response.put("summary", summary);
        return response;
    }

    @Transactional
    public Map<String, Object> create(Map<String, Object> payload) {
        Long projectId = parseLong(payload.get("projectId"));
        if (projectId == null) {
            throw new IllegalArgumentException("Project is required for RAB FDR.");
        }
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found."));
        RabFdr fdr = RabFdr.builder().project(project).build();
        applyFields(fdr, project, payload, true);
        RabFdr saved = rabFdrRepository.save(fdr);
        return toSingleDto(saved);
    }

    @Transactional
    public Map<String, Object> update(Long id, Map<String, Object> payload, boolean canOverrideDueDate) {
        RabFdr fdr = rabFdrRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RAB FDR entry not found."));
        Project project = fdr.getProject();
        applyFields(fdr, project, payload, canOverrideDueDate);
        RabFdr saved = rabFdrRepository.save(fdr);
        return toSingleDto(saved);
    }

    @Transactional
    public void delete(Long id) {
        RabFdr fdr = rabFdrRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RAB FDR entry not found."));
        rabFdrRepository.delete(fdr);
    }

    // --- Department-wise Release Rules ---

    @Transactional(readOnly = true)
    public List<DepartmentRabFdrRule> getAllRules() {
        return ruleRepository.findAllByOrderByDepartmentNameAsc();
    }

    @Transactional
    public DepartmentRabFdrRule saveRule(DepartmentRabFdrRule incoming, String actor) {
        if (incoming.getDepartmentName() == null || incoming.getDepartmentName().isBlank()) {
            throw new IllegalArgumentException("Department name is required.");
        }
        DepartmentRabFdrRule target;
        if (incoming.getId() != null) {
            target = ruleRepository.findById(incoming.getId()).orElseGet(DepartmentRabFdrRule::new);
        } else if (incoming.getDepartmentId() != null) {
            target = ruleRepository.findByDepartmentId(incoming.getDepartmentId()).orElseGet(DepartmentRabFdrRule::new);
        } else {
            target = ruleRepository.findByDepartmentNameIgnoreCase(incoming.getDepartmentName().trim())
                    .orElseGet(DepartmentRabFdrRule::new);
        }

        target.setDepartmentId(incoming.getDepartmentId());
        target.setDepartmentName(incoming.getDepartmentName().trim());
        target.setDefaultFdrPercent(incoming.getDefaultFdrPercent() != null ? incoming.getDefaultFdrPercent() : DEFAULT_PCT);
        target.setReleaseBasis(normalizeBasis(incoming.getReleaseBasis()));
        target.setReleaseDays(incoming.getReleaseDays() != null ? Math.max(0, incoming.getReleaseDays()) : 0);
        target.setReleaseMonths(incoming.getReleaseMonths() != null ? Math.max(0, incoming.getReleaseMonths()) : 0);
        target.setRuleDescription(incoming.getRuleDescription());
        target.setUpdatedBy(actor);
        return ruleRepository.save(target);
    }

    @Transactional
    public void deleteRule(Long id) {
        ruleRepository.deleteById(id);
    }

    private void applyFields(RabFdr fdr, Project project, Map<String, Object> payload, boolean allowManualOverride) {
        String billNo = payload.get("raBillNo") != null ? String.valueOf(payload.get("raBillNo")).trim() : "";
        if (billNo.isEmpty()) {
            throw new IllegalArgumentException("RA Bill No. is required.");
        }
        fdr.setRaBillNo(billNo);

        Long raBillId = parseLong(payload.get("raBillId"));
        if (raBillId != null) {
            RaBill bill = raBillRepository.findById(raBillId).orElse(null);
            fdr.setRaBill(bill);
        }

        fdr.setRaBillDate(parseDate(payload.get("raBillDate")));
        BigDecimal billAmt = safe(parseDecimal(payload.get("raBillAmount")));
        if (billAmt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("RA Bill Amount must be greater than 0.");
        }
        fdr.setRaBillAmount(billAmt);

        DepartmentRabFdrRule rule = findRuleForProject(project);
        BigDecimal pct = parseDecimal(payload.get("fdrPercent"));
        if (pct == null) {
            pct = rule != null ? rule.getDefaultFdrPercent() : DEFAULT_PCT;
        }
        if (pct.compareTo(BigDecimal.ZERO) <= 0 || pct.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("RAB FDR % must be between 0 and 100.");
        }
        fdr.setFdrPercent(pct);
        // Automatic formula: RAB FDR Amount = RA Bill Amount × RAB FDR % / 100
        fdr.setFdrAmount(billAmt.multiply(pct).divide(HUNDRED, 2, RoundingMode.HALF_UP));

        fdr.setFdrNo(trimOrNull(payload.get("fdrNo")));
        fdr.setBankName(trimOrNull(payload.get("bankName")));
        fdr.setSubmissionDate(parseDate(payload.get("submissionDate")));
        fdr.setMaturityDate(parseDate(payload.get("maturityDate")));
        fdr.setRemarks(trimOrNull(payload.get("remarks")));

        String status = normalizeStatus(payload.get("status"));
        fdr.setStatus(status);
        LocalDate actualRelDate = parseDate(payload.get("actualReleaseDate"));
        if (STATUS_RELEASED.equals(status)) {
            if (actualRelDate == null) {
                throw new IllegalArgumentException("Actual Release Date is required when RAB FDR status is Released.");
            }
            fdr.setActualReleaseDate(actualRelDate);
        } else {
            fdr.setActualReleaseDate(null);
        }

        boolean manualOverride = Boolean.TRUE.equals(payload.get("manualDueDateOverride"));
        LocalDate incomingDue = parseDate(payload.get("releaseDueDate"));
        String ruleLabel = buildRuleLabel(rule);
        fdr.setReleaseRuleLabel(ruleLabel);

        if (allowManualOverride && manualOverride && incomingDue != null) {
            fdr.setManualDueDateOverride(true);
            fdr.setReleaseDueDate(incomingDue);
        } else {
            fdr.setManualDueDateOverride(false);
            LocalDate computed = computeDueDate(fdr, project, rule);
            fdr.setReleaseDueDate(computed != null ? computed : incomingDue);
        }
    }

    private DepartmentRabFdrRule findRuleForProject(Project project) {
        if (project == null || project.getDepartmentName() == null) {
            return null;
        }
        String rawDept = project.getDepartmentName().trim();
        Long deptId = parseLong(rawDept);
        if (deptId != null) {
            Optional<DepartmentRabFdrRule> byId = ruleRepository.findByDepartmentId(deptId);
            if (byId.isPresent()) {
                return byId.get();
            }
        }
        return ruleRepository.findByDepartmentNameIgnoreCase(rawDept).orElse(null);
    }

    private LocalDate computeDueDate(RabFdr fdr, Project project, DepartmentRabFdrRule rule) {
        if (rule == null) {
            return fdr.getMaturityDate();
        }
        String basis = normalizeBasis(rule.getReleaseBasis());
        LocalDate base = switch (basis) {
            case "MATURITY_DATE" -> fdr.getMaturityDate();
            case "BILL_DATE" -> fdr.getRaBillDate();
            case "WORK_COMPLETION" -> project.getCompletionDateActual();
            case "DLP_END" -> project.getDlpEndedOn();
            case "MANUAL" -> null;
            default -> fdr.getSubmissionDate() != null ? fdr.getSubmissionDate() : fdr.getRaBillDate();
        };
        if (base == null) {
            return null;
        }
        int months = rule.getReleaseMonths() != null ? rule.getReleaseMonths() : 0;
        int days = rule.getReleaseDays() != null ? rule.getReleaseDays() : 0;
        LocalDate result = base;
        if (months > 0) {
            result = result.plusMonths(months);
        }
        if (days > 0) {
            result = result.plusDays(days);
        }
        return result;
    }

    private String buildRuleLabel(DepartmentRabFdrRule rule) {
        if (rule == null) {
            return "Manual / Maturity Date (No department rule set)";
        }
        if (rule.getRuleDescription() != null && !rule.getRuleDescription().isBlank()) {
            return rule.getRuleDescription().trim();
        }
        List<String> parts = new ArrayList<>();
        if (rule.getReleaseMonths() != null && rule.getReleaseMonths() > 0) {
            parts.add(rule.getReleaseMonths() + " month(s)");
        }
        if (rule.getReleaseDays() != null && rule.getReleaseDays() > 0) {
            parts.add(rule.getReleaseDays() + " day(s)");
        }
        String offset = parts.isEmpty() ? "On " : String.join(" ", parts) + " after ";
        return offset + rule.getReleaseBasis().replace('_', ' ');
    }

    private Map<String, Object> toSingleDto(RabFdr fdr) {
        Map<String, String> deptNames = departmentMasterService.getAllDepartmentMasters().stream()
                .filter(d -> d != null && d.getId() != null && d.getName() != null)
                .collect(Collectors.toMap(d -> d.getId().toString(), d -> d.getName(), (a, b) -> a));
        long daysLeft = fdr.getReleaseDueDate() != null
                ? ChronoUnit.DAYS.between(AppTime.today(), fdr.getReleaseDueDate())
                : 99999L;
        String alertStatus = "NONE";
        if (!STATUS_RELEASED.equalsIgnoreCase(fdr.getStatus()) && fdr.getReleaseDueDate() != null) {
            if (daysLeft < 0) {
                alertStatus = "OVERDUE";
            } else if (daysLeft <= 30) {
                alertStatus = "UPCOMING";
            }
        }
        return toDto(fdr, deptNames, daysLeft, alertStatus);
    }

    private Map<String, Object> toDto(RabFdr fdr, Map<String, String> deptNames, long daysLeft, String alertStatus) {
        Project p = fdr.getProject();
        String deptKey = p != null && p.getDepartmentName() != null ? p.getDepartmentName().trim() : "";
        String deptName = deptNames.getOrDefault(deptKey, deptKey);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", fdr.getId());
        map.put("projectId", p != null ? p.getId() : null);
        map.put("tenderId", p != null ? p.getTenderId() : null);
        map.put("packageNo", p != null ? p.getPackageNo() : null);
        map.put("projectName", p != null ? (p.getPackageNo() != null && !p.getPackageNo().isBlank() ? p.getPackageNo() : p.getTenderId()) : null);
        map.put("departmentName", deptName);
        map.put("raBillId", fdr.getRaBill() != null ? fdr.getRaBill().getId() : null);
        map.put("raBillNo", fdr.getRaBillNo());
        map.put("raBillDate", fdr.getRaBillDate());
        map.put("raBillAmount", fdr.getRaBillAmount());
        map.put("fdrPercent", fdr.getFdrPercent());
        map.put("fdrAmount", fdr.getFdrAmount());
        map.put("fdrNo", fdr.getFdrNo());
        map.put("bankName", fdr.getBankName());
        map.put("submissionDate", fdr.getSubmissionDate());
        map.put("maturityDate", fdr.getMaturityDate());
        map.put("releaseDueDate", fdr.getReleaseDueDate());
        map.put("releaseRuleLabel", fdr.getReleaseRuleLabel());
        map.put("manualDueDateOverride", Boolean.TRUE.equals(fdr.getManualDueDateOverride()));
        map.put("status", fdr.getStatus());
        map.put("actualReleaseDate", fdr.getActualReleaseDate());
        map.put("remarks", fdr.getRemarks());
        map.put("daysLeft", fdr.getReleaseDueDate() != null ? daysLeft : null);
        map.put("alertStatus", alertStatus);
        return map;
    }

    private String normalizeBasis(String raw) {
        if (raw == null || raw.isBlank()) return "SUBMISSION_DATE";
        String u = raw.trim().toUpperCase(Locale.ENGLISH);
        return switch (u) {
            case "MATURITY_DATE", "BILL_DATE", "WORK_COMPLETION", "DLP_END", "MANUAL" -> u;
            default -> "SUBMISSION_DATE";
        };
    }

    private String normalizeStatus(Object raw) {
        String s = raw != null ? String.valueOf(raw).trim() : STATUS_PENDING;
        if (STATUS_RELEASED.equalsIgnoreCase(s)) return STATUS_RELEASED;
        if (STATUS_SUBMITTED.equalsIgnoreCase(s)) return STATUS_SUBMITTED;
        return STATUS_PENDING;
    }

    private BigDecimal safe(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private String trimOrNull(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() || "null".equalsIgnoreCase(s) ? null : s;
    }

    private Long parseLong(Object raw) {
        if (raw == null) return null;
        try {
            String s = String.valueOf(raw).trim();
            return s.isEmpty() || "null".equalsIgnoreCase(s) ? null : Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private BigDecimal parseDecimal(Object raw) {
        if (raw == null) return null;
        if (raw instanceof BigDecimal bd) return bd;
        if (raw instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        String s = String.valueOf(raw).trim().replace(",", "");
        return s.isEmpty() || "null".equalsIgnoreCase(s) ? null : new BigDecimal(s);
    }

    private LocalDate parseDate(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() || "null".equalsIgnoreCase(s) ? null : LocalDate.parse(s.substring(0, Math.min(10, s.length())));
    }
}
