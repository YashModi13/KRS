package com.krs.backend.services;

import com.krs.backend.models.Approval;
import com.krs.backend.models.Project;
import com.krs.backend.models.RaBill;
import com.krs.backend.models.RaBillRateSettings;
import com.krs.backend.repositories.ApprovalRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.repositories.RaBillRateSettingsRepository;
import com.krs.backend.repositories.RaBillRepository;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class RaBillService {

    private static final String DEFAULT_AGENCY_NAME = "K. R. SAVANI";
    private static final String DEFAULT_STATUS = "Submitted";
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final RaBillRepository raBillRepository;
    private final ProjectRepository projectRepository;
    private final RaBillRateSettingsRepository rateSettingsRepository;
    private final DepartmentMasterService departmentMasterService;
    private final DepositService depositService;
    private final ApprovalRepository approvalRepository;
    private final S3StorageService s3StorageService;

    @Value("${app.messages.validation.withheld-release-date-required:Withheld Release Date is required when Withheld Status is Released.}")
    private String withheldReleaseDateRequiredMsg;

    @Value("${app.messages.validation.file-empty:Uploaded file cannot be empty.}")
    private String fileEmptyMsg;

    @Value("${aws.s3.ra-bills-prefix:ra-bills}")
    private String raBillsS3Prefix;

    @PersistenceContext
    private EntityManager entityManager;

    @Value("${file.ra-bill-upload-dir:uploads/ra-bills}")
    private String uploadDir;

    public RaBillService(RaBillRepository raBillRepository,
                         ProjectRepository projectRepository,
                         RaBillRateSettingsRepository rateSettingsRepository,
                         DepartmentMasterService departmentMasterService,
                         DepositService depositService,
                         ApprovalRepository approvalRepository,
                         S3StorageService s3StorageService) {
        this.raBillRepository = raBillRepository;
        this.projectRepository = projectRepository;
        this.rateSettingsRepository = rateSettingsRepository;
        this.departmentMasterService = departmentMasterService;
        this.depositService = depositService;
        this.approvalRepository = approvalRepository;
        this.s3StorageService = s3StorageService;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getProjectBillSummaries(String scope, String search, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(0, offset);
        String effectiveScope = hasText(scope) ? scope.trim().toLowerCase(Locale.ENGLISH) : "active";

        Map<Long, BigDecimal[]> aggMap = loadProjectAggregates();
        Set<Long> activeProjectIds = loadActiveProjectIds();
        Map<Long, RaBill> latestBillMap = loadLatestBillByProject();
        Map<String, String> deptMap = loadDepartmentNameMap();

        Specification<Project> spec = buildProjectSummarySpec(effectiveScope, search, aggMap.keySet());
        PageRequest pageRequest = PageRequest.of(safeOffset / safeLimit, safeLimit, Sort.by(Sort.Direction.DESC, "id"));
        Page<Project> page = projectRepository.findAll(spec, pageRequest);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Project p : page.getContent()) {
            rows.add(toProjectSummaryRow(p, aggMap.get(p.getId()), latestBillMap.get(p.getId()), deptMap));
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", rows);
        response.put("total", page.getTotalElements());
        response.put("summary", buildGlobalSummary(effectiveScope, aggMap, activeProjectIds));
        return response;
    }

    private Map<Long, BigDecimal[]> loadProjectAggregates() {
        Set<Long> activeIds = projectRepository.findByArchivedToNewTenderFalseOrArchivedToNewTenderIsNull().stream()
                .map(Project::getId)
                .collect(Collectors.toSet());
        Map<Long, BigDecimal[]> aggMap = new HashMap<>();
        for (Object[] row : raBillRepository.summarizeByProject()) {
            Long projectId = (Long) row[0];
            if (!activeIds.contains(projectId)) {
                continue;
            }
            long count = ((Number) row[1]).longValue();
            BigDecimal gross = toBigDecimal(row[2]);
            BigDecimal netPaid = toBigDecimal(row[3]);
            BigDecimal withheldBal = toBigDecimal(row[4]);
            aggMap.put(projectId, new BigDecimal[]{ BigDecimal.valueOf(count), gross, netPaid, withheldBal });
        }
        return aggMap;
    }

    private Map<Long, RaBill> loadLatestBillByProject() {
        Map<Long, RaBill> latestMap = new HashMap<>();
        for (RaBill bill : raBillRepository.findAllByOrderByUpdatedAtDescIdDesc()) {
            if (bill.getProject() == null || bill.getProject().getId() == null) {
                continue;
            }
            Long pid = bill.getProject().getId();
            RaBill current = latestMap.get(pid);
            int seq = bill.getBillSequenceNo() != null ? bill.getBillSequenceNo() : 0;
            int currentSeq = (current != null && current.getBillSequenceNo() != null) ? current.getBillSequenceNo() : -1;
            if (current == null || seq > currentSeq) {
                latestMap.put(pid, bill);
            }
        }
        return latestMap;
    }

    private Map<String, String> loadDepartmentNameMap() {
        return departmentMasterService.getAllDepartmentMasters().stream()
                .filter(d -> d != null && d.getId() != null && d.getName() != null)
                .collect(Collectors.toMap(d -> d.getId().toString(), d -> d.getName(), (a, b) -> a));
    }

    private void addActiveProjectPredicates(jakarta.persistence.criteria.Root<Project> root,
                                            jakarta.persistence.criteria.CriteriaBuilder cb,
                                            List<Predicate> predicates) {
        predicates.add(cb.or(
                cb.isNull(root.get("archivedToNewTender")),
                cb.isFalse(root.get("archivedToNewTender"))
        ));
        jakarta.persistence.criteria.Expression<String> statusLower = cb.lower(cb.coalesce(root.get("status"), ""));
        jakarta.persistence.criteria.Expression<String> awardedLower = cb.lower(cb.coalesce(root.get("workAwardedStatus"), ""));
        predicates.add(cb.not(statusLower.in("completed", "work completed", "tender not awarded", "tender documents not submitted")));
        predicates.add(cb.not(awardedLower.in("work completed", "not", "not awarded")));
    }

    private Specification<Project> buildProjectSummarySpec(String scope, String search, Set<Long> billedProjectIds) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if ("active".equals(scope)) {
                addActiveProjectPredicates(root, cb, predicates);
            } else if ("billed".equals(scope)) {
                predicates.add(cb.or(
                        cb.isNull(root.get("archivedToNewTender")),
                        cb.isFalse(root.get("archivedToNewTender"))
                ));
                predicates.add(billedProjectIds.isEmpty()
                        ? cb.disjunction()
                        : root.get("id").in(billedProjectIds));
            } else if ("unbilled".equals(scope)) {
                addActiveProjectPredicates(root, cb, predicates);
                if (!billedProjectIds.isEmpty()) {
                    predicates.add(cb.not(root.get("id").in(billedProjectIds)));
                }
            } else {
                predicates.add(cb.or(
                        cb.isNull(root.get("archivedToNewTender")),
                        cb.isFalse(root.get("archivedToNewTender"))
                ));
            }

            if (hasText(search)) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ENGLISH) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("tenderId"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("noticeNo"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("packageNo"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("nameOfWork"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("workOrderNumber"), "")), pattern)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private Map<String, Object> toProjectSummaryRow(Project p, BigDecimal[] agg, RaBill latest, Map<String, String> deptMap) {
        Map<String, Object> row = new LinkedHashMap<>();
        String deptKey = p.getDepartmentName() != null ? p.getDepartmentName().trim() : "";
        String deptDisplay = deptMap.getOrDefault(deptKey, deptKey);

        row.put("projectId", p.getId());
        row.put("tenderId", p.getTenderId());
        row.put("noticeNo", p.getNoticeNo());
        row.put("packageNo", p.getPackageNo());
        row.put("nameOfWork", p.getNameOfWork());
        row.put("departmentName", deptDisplay);
        row.put("workOrderNumber", p.getWorkOrderNumber());
        row.put("workOrderDate", p.getWorkOrderDate());
        row.put("tenderedCost", p.getEffectiveContractAmount());
        row.put("quotedCost", p.getQuotedCost() != null ? p.getQuotedCost() : p.getTenderedCost());
        row.put("finalContractAmount", p.getEffectiveContractAmount());
        row.put("negotiationDone", p.getNegotiationDone());
        row.put("estimatedTenderCost", p.getEstimatedTenderCost());
        row.put("workAwardedStatus", p.getWorkAwardedStatus());
        row.put("status", p.getStatus());

        BigDecimal grossBilled = agg != null ? agg[1] : BigDecimal.ZERO;
        BigDecimal baseCost = resolveProjectContractCost(p);
        BigDecimal pendingCost = baseCost.subtract(grossBilled);

        row.put("billCount", agg != null ? agg[0].longValue() : 0L);
        row.put("totalGrossBilled", grossBilled);
        row.put("remainingTenderedCost", pendingCost);
        row.put("totalNetPaid", agg != null ? agg[2] : BigDecimal.ZERO);
        row.put("withheldBalance", agg != null ? agg[3] : BigDecimal.ZERO);
        row.put("latestBillNumber", latest != null ? latest.getRaBillNumber() : null);
        row.put("latestBillDate", latest != null ? latest.getDateOfBill() : null);
        row.put("latestBillFinal", latest != null && Boolean.TRUE.equals(latest.getIsFinalBill()));
        return row;
    }

    private Set<Long> loadActiveProjectIds() {
        return projectRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            addActiveProjectPredicates(root, cb, predicates);
            return cb.and(predicates.toArray(new Predicate[0]));
        }).stream().map(Project::getId).collect(Collectors.toSet());
    }

    private Map<String, Object> buildGlobalSummary(String scope, Map<Long, BigDecimal[]> aggMap, Set<Long> activeProjectIds) {
        long allBills = 0L;
        BigDecimal allGross = BigDecimal.ZERO;
        BigDecimal allNet = BigDecimal.ZERO;
        BigDecimal allWithheld = BigDecimal.ZERO;

        long scopedProjectsBilled = 0L;
        long scopedBills = 0L;
        BigDecimal scopedGross = BigDecimal.ZERO;
        BigDecimal scopedNet = BigDecimal.ZERO;
        BigDecimal scopedWithheld = BigDecimal.ZERO;

        boolean activeOnly = "active".equals(scope);
        boolean unbilledOnly = "unbilled".equals(scope);

        for (Map.Entry<Long, BigDecimal[]> entry : aggMap.entrySet()) {
            Long projectId = entry.getKey();
            BigDecimal[] agg = entry.getValue();
            long count = agg[0].longValue();

            allBills += count;
            allGross = allGross.add(agg[1]);
            allNet = allNet.add(agg[2]);
            allWithheld = allWithheld.add(agg[3]);

            boolean includeInScope = !unbilledOnly && (!activeOnly || activeProjectIds.contains(projectId));
            if (includeInScope) {
                scopedProjectsBilled++;
                scopedBills += count;
                scopedGross = scopedGross.add(agg[1]);
                scopedNet = scopedNet.add(agg[2]);
                scopedWithheld = scopedWithheld.add(agg[3]);
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("activeProjects", (long) activeProjectIds.size());
        summary.put("projectsBilled", scopedProjectsBilled);
        summary.put("totalBills", scopedBills);
        summary.put("totalGrossBilled", scopedGross);
        summary.put("totalNetPayment", scopedNet);
        summary.put("totalWithheldBalance", scopedWithheld);
        summary.put("allProjectsBilled", (long) aggMap.size());
        summary.put("allBillsCount", allBills);
        summary.put("allGrossBilled", allGross);
        summary.put("allNetPayment", allNet);
        summary.put("allWithheldBalance", allWithheld);
        return summary;
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        if (val instanceof Number num) {
            return BigDecimal.valueOf(num.doubleValue());
        }
        return BigDecimal.ZERO;
    }

    @Transactional(readOnly = true)
    public RaBillRateSettings getDefaultRates() {
        return getDefaultRatesInternal();
    }

    @Transactional
    public RaBillRateSettings updateDefaultRates(RaBillRateSettings incoming) {
        RaBillRateSettings settings = getDefaultRatesInternal();
        settings.setId(RaBillRateSettings.SINGLETON_ID);
        settings.setCgstRate(sanitizeRate(incoming.getCgstRate(), new BigDecimal("9.00")));
        settings.setSgstRate(sanitizeRate(incoming.getSgstRate(), new BigDecimal("9.00")));
        settings.setRmRate(sanitizeRate(incoming.getRmRate(), new BigDecimal("5.00")));
        settings.setTdsRate(sanitizeRate(incoming.getTdsRate(), new BigDecimal("2.00")));
        settings.setLabourCessRate(sanitizeRate(incoming.getLabourCessRate(), new BigDecimal("1.00")));
        settings.setCgstTdsRate(sanitizeRate(incoming.getCgstTdsRate(), new BigDecimal("1.00")));
        settings.setSgstTdsRate(sanitizeRate(incoming.getSgstTdsRate(), new BigDecimal("1.00")));
        return rateSettingsRepository.save(settings);
    }

    private RaBillRateSettings getDefaultRatesInternal() {
        return rateSettingsRepository.findById(RaBillRateSettings.SINGLETON_ID)
                .orElseGet(RaBillRateSettings::createDefaults);
    }

    private BigDecimal sanitizeRate(BigDecimal value, BigDecimal fallback) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            return fallback;
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional(readOnly = true)
    public List<RaBill> getAllRaBills(Long projectId, String status, String search) {
        List<RaBill> bills = projectId != null
                ? raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(projectId)
                : raBillRepository.findAllByOrderByUpdatedAtDescIdDesc();

        for (RaBill bill : bills) {
            if (bill.getProject() != null) {
                Hibernate.initialize(bill.getProject());
            }
        }

        return bills.stream()
                .filter(bill -> matchesStatus(bill, status))
                .filter(bill -> matchesSearch(bill, search))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RaBill> getRaBillsByProject(Long projectId) {
        List<RaBill> bills = raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(projectId);
        for (RaBill bill : bills) {
            if (bill.getProject() != null) {
                Hibernate.initialize(bill.getProject());
            }
        }
        return bills;
    }

    @Transactional(readOnly = true)
    public RaBill getRaBillById(Long id) {
        RaBill bill = raBillRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RA Bill not found with id: " + id));
        if (bill.getProject() != null) {
            Hibernate.initialize(bill.getProject());
        }
        return bill;
    }

    @Transactional(readOnly = true)
    public RaBill buildNextBillTemplate(Long projectId) {
        Project project = findProjectOrThrow(projectId);
        List<RaBill> existing = raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(projectId);
        Project projectSnapshot = buildScalarProjectSnapshot(project);

        int nextSeq = existing.size() + 1;
        for (RaBill b : existing) {
            if (b.getBillSequenceNo() != null && b.getBillSequenceNo() >= nextSeq) {
                nextSeq = b.getBillSequenceNo() + 1;
            }
        }

        BigDecimal lastBillPaid = BigDecimal.ZERO;
        LocalDate dateOfLastPayment = null;
        BigDecimal cumulativePrevious = BigDecimal.ZERO;
        BigDecimal previousWithheld = BigDecimal.ZERO;
        String lastPan = null;
        String lastBank = null;
        String lastExtension = null;

        for (RaBill b : existing) {
            BigDecimal billGross = safeAmount(resolveBillGross(b));
            cumulativePrevious = cumulativePrevious.add(billGross);
            lastBillPaid = billGross;
            dateOfLastPayment = b.getDateOfBill() != null ? b.getDateOfBill() : b.getPaidDate();
            previousWithheld = previousWithheld.add(safeAmount(b.getWithheldAmount()))
                    .subtract(safeAmount(b.getWithheldRelease()));
            if (hasText(b.getPanNumber())) {
                lastPan = b.getPanNumber();
            }
            if (hasText(b.getBankName())) {
                lastBank = b.getBankName();
            }
            if (hasText(b.getExtensionTimePeriod())) {
                lastExtension = b.getExtensionTimePeriod();
            }
        }

        RaBillRateSettings defaults = getDefaultRatesInternal();

        return RaBill.builder()
                .project(projectSnapshot)
                .billSequenceNo(nextSeq)
                .raBillNumber(formatOrdinalBillLabel(nextSeq, false))
                .isFinalBill(false)
                .nameOfAgency(DEFAULT_AGENCY_NAME)
                .nameOfWorkSnapshot(resolveNameOfWork(project))
                .securityDepositAmountSnapshot(project.getSecurityDepositAmount())
                .fdrNoDate(project.getSdFdrNo())
                .timePeriodSnapshot(project.getTimeLimit())
                .extensionTimePeriod(lastExtension)
                .panNumber(lastPan)
                .bankName(lastBank)
                .lastBillPaidAmount(lastBillPaid)
                .dateOfLastPayment(dateOfLastPayment)
                .dateOfBill(LocalDate.now(ZoneId.systemDefault()))
                .paidDate(LocalDate.now(ZoneId.systemDefault()))
                .amountPaidUptoPreviousBills(cumulativePrevious)
                .totalAmountOfCurrentRaBill(BigDecimal.ZERO)
                .totalAmountUptoThisBill(cumulativePrevious)
                .cgstRate(defaults.getCgstRate())
                .sgstRate(defaults.getSgstRate())
                .rmRate(defaults.getRmRate())
                .tdsRate(defaults.getTdsRate())
                .labourCessRate(defaults.getLabourCessRate())
                .cgstTdsRate(defaults.getCgstTdsRate())
                .sgstTdsRate(defaults.getSgstTdsRate())
                .withheldAmount(BigDecimal.ZERO)
                .withheldRelease(BigDecimal.ZERO)
                .liquidityDamage(BigDecimal.ZERO)
                .invoiceSubmitted(true)
                .billDeposited(false)
                .status(DEFAULT_STATUS)
                .build();
    }

    private Project buildScalarProjectSnapshot(Project source) {
        String rawDept = source.getDepartmentName();
        String deptDisplay = rawDept;
        if (rawDept != null && !rawDept.isBlank()) {
            deptDisplay = departmentMasterService.getAllDepartmentMasters().stream()
                    .filter(d -> d != null && d.getId() != null && d.getId().toString().equals(rawDept.trim()))
                    .map(d -> d.getName())
                    .findFirst()
                    .orElse(rawDept);
        }
        return Project.builder()
                .id(source.getId())
                .tenderId(source.getTenderId())
                .noticeNo(source.getNoticeNo())
                .packageNo(source.getPackageNo())
                .departmentName(deptDisplay)
                .nameOfWork(source.getNameOfWork())
                .workOrderNumber(source.getWorkOrderNumber())
                .workOrderDate(source.getWorkOrderDate())
                .estimatedTenderCost(source.getEstimatedTenderCost())
                .tenderedCost(source.getTenderedCost())
                .finalContractAmount(source.getFinalContractAmount())
                .securityDepositAmount(source.getSecurityDepositAmount())
                .sdFdrNo(source.getSdFdrNo())
                .timeLimit(source.getTimeLimit())
                .status(source.getStatus())
                .build();
    }

    @Transactional
    public RaBill createRaBill(Long projectId, RaBill incoming) {
        Project project = findProjectOrThrow(projectId);
        List<RaBill> existing = raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(projectId);

        int assignedSeq = resolveNextSequence(incoming.getBillSequenceNo(), existing);
        RaBill bill = new RaBill();
        bill.setProject(project);
        bill.setBillSequenceNo(assignedSeq);
        applyChecklistFields(bill, incoming, project);
        computeMissingFinancials(bill);
        validateBillLimits(project, bill, null);

        RaBill saved = raBillRepository.save(bill);
        recalculateProjectCumulativeChain(projectId);
        depositService.syncFromProject(project);
        return getRaBillById(saved.getId());
    }

    @Transactional
    public RaBill updateRaBill(Long id, RaBill incoming) {
        RaBill bill = raBillRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RA Bill not found with id: " + id));
        Project project = bill.getProject();
        if (incoming.getBillSequenceNo() != null && incoming.getBillSequenceNo() > 0) {
            bill.setBillSequenceNo(incoming.getBillSequenceNo());
        }
        applyChecklistFields(bill, incoming, project);
        computeMissingFinancials(bill);
        validateBillLimits(project, bill, id);

        raBillRepository.save(bill);
        if (project != null && project.getId() != null) {
            recalculateProjectCumulativeChain(project.getId());
            depositService.syncFromProject(project);
        }
        return getRaBillById(id);
    }

    private void validateBillLimits(Project project, RaBill bill, Long excludeBillId) {
        if (project == null || project.getId() == null) {
            return;
        }
        BigDecimal gross = safeAmount(bill.getGrossBillAmount());
        if (gross.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Gross Bill Amount must be greater than 0.");
        }

        BigDecimal maxNumeric = new BigDecimal("9999999999999999.99");
        if (gross.compareTo(maxNumeric) > 0) {
            throw new IllegalArgumentException("Gross Bill Amount exceeds the maximum supported value.");
        }

        BigDecimal baseCost = resolveProjectContractCost(project);
        if (baseCost.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Project Tender Cost (Cost of W.O.) is ₹0.00. Please set Tendered Cost or Estimated Cost on this project before submitting an RA Bill.");
        }

        if (bill.getSecurityDepositAmountSnapshot() != null) {
            BigDecimal sd = bill.getSecurityDepositAmountSnapshot();
            if (sd.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Security Deposit Amount cannot be negative.");
            }
            if (sd.compareTo(maxNumeric) > 0) {
                throw new IllegalArgumentException("Security Deposit Amount is too large.");
            }
            if (sd.compareTo(baseCost) > 0) {
                throw new IllegalArgumentException(
                        String.format("Security Deposit Amount (₹%s) cannot exceed Project Tender Cost (₹%s).",
                                sd.toPlainString(), baseCost.toPlainString()));
            }
        }

        BigDecimal otherBillsTotal = BigDecimal.ZERO;
        for (RaBill existingBill : raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(project.getId())) {
            if (excludeBillId != null && excludeBillId.equals(existingBill.getId())) {
                continue;
            }
            otherBillsTotal = otherBillsTotal.add(safeAmount(resolveBillGross(existingBill)));
        }
        BigDecimal projectedTotal = otherBillsTotal.add(gross);
        if (projectedTotal.compareTo(baseCost) > 0) {
            BigDecimal remaining = baseCost.subtract(otherBillsTotal);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) {
                remaining = BigDecimal.ZERO;
            }
            throw new IllegalArgumentException(
                    String.format("Total RA Bills (₹%s) cannot exceed Project Tender Cost (₹%s). Remaining balance allowed: ₹%s.",
                            projectedTotal.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                            baseCost.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                            remaining.setScale(2, RoundingMode.HALF_UP).toPlainString()));
        }
    }

    @Transactional
    public void deleteRaBill(Long id) {
        RaBill bill = raBillRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RA Bill not found with id: " + id));
        Long projectId = bill.getProject() != null ? bill.getProject().getId() : null;
        deleteStoredFileIfExists(bill.getDeptRaBillCopyFile());
        raBillRepository.delete(bill);
        if (projectId != null) {
            recalculateProjectCumulativeChain(projectId);
            projectRepository.findById(projectId).ifPresent(depositService::syncFromProject);
        }
    }

    @Transactional
    public RaBill uploadBillCopy(Long id, MultipartFile file) throws IOException {
        RaBill bill = raBillRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RA Bill not found with id: " + id));
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(fileEmptyMsg);
        }

        String rawName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "ra_bill_copy.pdf";
        String originalFilename = extractBaseFilename(rawName);
        int dotIdx = originalFilename.lastIndexOf('.');
        String ext = (dotIdx >= 0 && dotIdx < originalFilename.length() - 1)
                ? originalFilename.substring(dotIdx + 1).toLowerCase(java.util.Locale.ROOT)
                : "";
        if (!java.util.Set.of("pdf", "png", "jpg", "jpeg", "webp", "doc", "docx", "xls", "xlsx").contains(ext)) {
            throw new IllegalArgumentException("Unsupported RA bill copy file type. Allowed: PDF, PNG, JPG, WEBP, DOC/DOCX, XLS/XLSX.");
        }
        String sanitized = originalFilename.replaceAll("[^a-zA-Z0-9._-]", "_");
        long projectId = bill.getProject() != null && bill.getProject().getId() != null ? bill.getProject().getId() : 0L;
        String storedName = "project_" + projectId + "_bill_" + id + "_" + System.currentTimeMillis() + "_" + sanitized;
        String contentType = file.getContentType();

        String storedReference = storeBillFile(storedName, file, contentType);

        deleteStoredFileIfExists(bill.getDeptRaBillCopyFile());
        bill.setDeptRaBillCopyFile(storedReference);
        bill.setBillFileName(originalFilename.length() > 500 ? originalFilename.substring(0, 500) : originalFilename);
        bill.setBillFileContentType(contentType);
        raBillRepository.save(bill);
        return getRaBillById(id);
    }

    private String storeBillFile(String storedName, MultipartFile file, String contentType) throws IOException {
        if (s3StorageService.isEnabled()) {
            String key = s3StorageService.buildSafeKey(raBillsS3Prefix, storedName);
            return s3StorageService.uploadObject(key, file.getInputStream(), file.getSize(), contentType);
        }
        Path storageDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        Files.createDirectories(storageDir);
        Path targetPath = storageDir.resolve(storedName);
        Files.copy(file.getInputStream(), targetPath, StandardCopyOption.REPLACE_EXISTING);
        return targetPath.toString();
    }

    private String extractBaseFilename(String rawName) {
        String cleaned = StringUtils.cleanPath(rawName);
        int lastSlash = Math.max(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'));
        String baseName = lastSlash >= 0 ? cleaned.substring(lastSlash + 1) : cleaned;
        return baseName.isBlank() ? "ra_bill_copy.pdf" : baseName;
    }

    @Transactional(readOnly = true)
    public Resource loadBillCopyAsResource(Long id) throws IOException {
        RaBill bill = raBillRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RA Bill not found with id: " + id));
        String storedPath = bill.getDeptRaBillCopyFile();
        if (!hasText(storedPath)) {
            throw new FileNotFoundException("No file uploaded for RA Bill id: " + id);
        }
        if (s3StorageService.isS3Reference(storedPath)) {
            String key = s3StorageService.extractKey(storedPath);
            return new InputStreamResource(s3StorageService.openObjectStream(key));
        }
        Path filePath = Paths.get(storedPath).normalize();
        Resource resource = new UrlResource(filePath.toUri());
        if (resource.exists() && resource.isReadable()) {
            return resource;
        }
        throw new FileNotFoundException("Stored RA Bill file not found: " + bill.getBillFileName());
    }

    @Transactional
    public RaBill removeBillCopy(Long id) {
        RaBill bill = raBillRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("RA Bill not found with id: " + id));
        deleteStoredFileIfExists(bill.getDeptRaBillCopyFile());
        bill.setDeptRaBillCopyFile(null);
        bill.setBillFileName(null);
        bill.setBillFileContentType(null);
        raBillRepository.save(bill);
        return getRaBillById(id);
    }

    private void recalculateProjectCumulativeChain(Long projectId) {
        List<RaBill> bills = raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(projectId);
        BigDecimal runningTotal = BigDecimal.ZERO;
        BigDecimal prevGross = BigDecimal.ZERO;
        LocalDate prevDate = null;
        int seq = 1;

        for (RaBill bill : bills) {
            if (bill.getBillSequenceNo() == null || bill.getBillSequenceNo() <= 0) {
                bill.setBillSequenceNo(seq);
            }
            if (!hasText(bill.getRaBillNumber())) {
                bill.setRaBillNumber(formatOrdinalBillLabel(bill.getBillSequenceNo(), Boolean.TRUE.equals(bill.getIsFinalBill())));
            }
            BigDecimal currentGross = safeAmount(resolveBillGross(bill));
            bill.setLastBillPaidAmount(prevGross);
            bill.setDateOfLastPayment(prevDate);
            bill.setAmountPaidUptoPreviousBills(runningTotal);
            bill.setTotalAmountOfCurrentRaBill(currentGross);
            bill.setTotalRaBillAmount(currentGross);
            runningTotal = runningTotal.add(currentGross);
            bill.setTotalAmountUptoThisBill(runningTotal);

            prevGross = currentGross;
            prevDate = bill.getDateOfBill() != null ? bill.getDateOfBill() : bill.getPaidDate();
            seq++;
        }
        raBillRepository.saveAll(bills);

        final BigDecimal totalBilled = runningTotal;
        projectRepository.findById(projectId).ifPresent(project -> {
            BigDecimal baseCost = resolveProjectContractCost(project);
            project.setWorkCompletedAmount(totalBilled);
            project.setPendingWorkAmount(baseCost.subtract(totalBilled));
            projectRepository.save(project);
        });
    }

    private BigDecimal resolveProjectContractCost(Project project) {
        if (project == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal effectiveContract = project.getEffectiveContractAmount();
        BigDecimal baseCost = (effectiveContract != null && effectiveContract.compareTo(BigDecimal.ZERO) > 0)
                ? effectiveContract
                : safeAmount(project.getEstimatedTenderCost());
        BigDecimal additionalAmount = BigDecimal.ZERO;
        if (project.getId() != null) {
            for (Approval approval : approvalRepository.findByProjectId(project.getId())) {
                if (approval.getAmount() != null) {
                    additionalAmount = additionalAmount.add(approval.getAmount());
                }
            }
        }
        return baseCost.add(additionalAmount);
    }

    private void resolveDepartmentDisplayOnProject(Project project) {
        if (project == null || !hasText(project.getDepartmentName())) {
            return;
        }
        String key = project.getDepartmentName().trim();
        Map<String, String> deptMap = loadDepartmentNameMap();
        if (deptMap.containsKey(key)) {
            project.setDepartmentName(deptMap.get(key));
        }
    }

    private void applyChecklistFields(RaBill target, RaBill incoming, Project project) {
        boolean isFinal = Boolean.TRUE.equals(incoming.getIsFinalBill());
        target.setIsFinalBill(isFinal);
        String label = hasText(incoming.getRaBillNumber())
                ? incoming.getRaBillNumber().trim()
                : formatOrdinalBillLabel(target.getBillSequenceNo(), isFinal);
        target.setRaBillNumber(label);

        target.setNameOfAgency(hasText(incoming.getNameOfAgency()) ? incoming.getNameOfAgency().trim() : DEFAULT_AGENCY_NAME);
        target.setPanNumber(incoming.getPanNumber());
        target.setBankName(incoming.getBankName());
        target.setSitePossessionCsNo(incoming.getSitePossessionCsNo());
        target.setExtensionTimePeriod(incoming.getExtensionTimePeriod());
        target.setNameOfWorkSnapshot(hasText(incoming.getNameOfWorkSnapshot()) ? incoming.getNameOfWorkSnapshot() : resolveNameOfWork(project));
        BigDecimal sdSnapshot = incoming.getSecurityDepositAmountSnapshot();
        if (sdSnapshot == null && project != null) {
            sdSnapshot = project.getSecurityDepositAmount();
        }
        target.setSecurityDepositAmountSnapshot(sdSnapshot);

        String fdrSnapshot = incoming.getFdrNoDate();
        if (!hasText(fdrSnapshot) && project != null) {
            fdrSnapshot = project.getSdFdrNo();
        }
        target.setFdrNoDate(fdrSnapshot);

        String timePeriodSnapshot = incoming.getTimePeriodSnapshot();
        if (!hasText(timePeriodSnapshot) && project != null) {
            timePeriodSnapshot = project.getTimeLimit();
        }
        target.setTimePeriodSnapshot(timePeriodSnapshot);

        target.setDateOfBill(incoming.getDateOfBill());
        target.setPassedDate(incoming.getPassedDate());
        target.setPaidDate(incoming.getPaidDate());
        target.setGrossBillAmount(safeAmount(resolveBillGross(incoming)));
        target.setCgst9Percent(incoming.getCgst9Percent());
        target.setSgst9Percent(incoming.getSgst9Percent());
        target.setTotalGst(incoming.getTotalGst());
        target.setNetBillAmount(incoming.getNetBillAmount());
        target.setRabFdrEnabled(Boolean.TRUE.equals(incoming.getRabFdrEnabled()));
        target.setRm5Percent(Boolean.TRUE.equals(incoming.getRabFdrEnabled()) ? BigDecimal.ZERO : incoming.getRm5Percent());
        target.setTds2Percent(incoming.getTds2Percent());
        target.setLabourCess1Percent(incoming.getLabourCess1Percent());
        target.setCgst1Percent(incoming.getCgst1Percent());
        target.setSgst1Percent(incoming.getSgst1Percent());

        RaBillRateSettings defaults = getDefaultRatesInternal();
        target.setCgstRate(sanitizeRate(incoming.getCgstRate(), defaults.getCgstRate()));
        target.setSgstRate(sanitizeRate(incoming.getSgstRate(), defaults.getSgstRate()));
        target.setRmRate(sanitizeRate(incoming.getRmRate(), defaults.getRmRate()));
        target.setTdsRate(sanitizeRate(incoming.getTdsRate(), defaults.getTdsRate()));
        target.setLabourCessRate(sanitizeRate(incoming.getLabourCessRate(), defaults.getLabourCessRate()));
        target.setCgstTdsRate(sanitizeRate(incoming.getCgstTdsRate(), defaults.getCgstTdsRate()));
        target.setSgstTdsRate(sanitizeRate(incoming.getSgstTdsRate(), defaults.getSgstTdsRate()));

        target.setWithheldAmount(isFinal ? BigDecimal.ZERO : safeAmount(incoming.getWithheldAmount()));
        target.setWithheldRelease(safeAmount(incoming.getWithheldRelease()));
        String wStatus = hasText(incoming.getWithheldStatus()) ? incoming.getWithheldStatus().trim() : "Not Released";
        if ("Released".equalsIgnoreCase(wStatus)) {
            if (incoming.getWithheldReleaseDate() == null) {
                throw new IllegalArgumentException(withheldReleaseDateRequiredMsg);
            }
            target.setWithheldStatus("Released");
            target.setWithheldReleaseDate(incoming.getWithheldReleaseDate());
            if (project != null) {
                project.setWithheldStatus("Released");
                project.setWithheldReleaseDate(incoming.getWithheldReleaseDate());
                projectRepository.save(project);
            }
        } else {
            target.setWithheldStatus("Not Released");
            target.setWithheldReleaseDate(null);
        }
        target.setLiquidityDamage(safeAmount(incoming.getLiquidityDamage()));
        target.setNetPayment(incoming.getNetPayment());

        target.setInvoiceSubmitted(incoming.getInvoiceSubmitted() != null ? incoming.getInvoiceSubmitted() : Boolean.TRUE);
        target.setBillDeposited(incoming.getBillDeposited() != null ? incoming.getBillDeposited() : Boolean.FALSE);
        target.setBillCheckPersonName(incoming.getBillCheckPersonName());
        target.setPreAuditRemarks(incoming.getPreAuditRemarks());
        target.setRemarks(incoming.getRemarks());
        target.setStatus(hasText(incoming.getStatus()) ? incoming.getStatus().trim() : DEFAULT_STATUS);
    }

    private void computeMissingFinancials(RaBill bill) {
        RaBillRateSettings defaults = getDefaultRatesInternal();
        BigDecimal cgstRate = sanitizeRate(bill.getCgstRate(), defaults.getCgstRate());
        BigDecimal sgstRate = sanitizeRate(bill.getSgstRate(), defaults.getSgstRate());
        BigDecimal rmRate = sanitizeRate(bill.getRmRate(), defaults.getRmRate());
        BigDecimal tdsRate = sanitizeRate(bill.getTdsRate(), defaults.getTdsRate());
        BigDecimal cessRate = sanitizeRate(bill.getLabourCessRate(), defaults.getLabourCessRate());
        BigDecimal cgstTdsRate = sanitizeRate(bill.getCgstTdsRate(), defaults.getCgstTdsRate());
        BigDecimal sgstTdsRate = sanitizeRate(bill.getSgstTdsRate(), defaults.getSgstTdsRate());

        bill.setCgstRate(cgstRate);
        bill.setSgstRate(sgstRate);
        bill.setRmRate(rmRate);
        bill.setTdsRate(tdsRate);
        bill.setLabourCessRate(cessRate);
        bill.setCgstTdsRate(cgstTdsRate);
        bill.setSgstTdsRate(sgstTdsRate);

        BigDecimal gross = safeAmount(bill.getGrossBillAmount());
        BigDecimal totalGstPct = cgstRate.add(sgstRate);
        BigDecimal gstDivisor = BigDecimal.ONE.add(totalGstPct.divide(HUNDRED, 6, RoundingMode.HALF_UP));
        BigDecimal netBill = bill.getNetBillAmount() != null
                ? bill.getNetBillAmount()
                : gross.divide(gstDivisor, 0, RoundingMode.HALF_UP);
        bill.setNetBillAmount(netBill);

        if (bill.getCgst9Percent() == null) {
            bill.setCgst9Percent(pctOf(netBill, cgstRate));
        }
        if (bill.getSgst9Percent() == null) {
            bill.setSgst9Percent(pctOf(netBill, sgstRate));
        }
        if (bill.getTotalGst() == null) {
            bill.setTotalGst(gross.subtract(netBill).setScale(0, RoundingMode.HALF_UP));
        }
        if (Boolean.TRUE.equals(bill.getRabFdrEnabled())) {
            // List 6 Req 6: When an FDR is submitted against this RA Bill, do NOT deduct RM from the bill
            bill.setRm5Percent(BigDecimal.ZERO);
        } else if (bill.getRm5Percent() == null) {
            bill.setRm5Percent(pctOf(gross, rmRate));
        }
        if (bill.getTds2Percent() == null) {
            bill.setTds2Percent(pctOf(netBill, tdsRate));
        }
        if (bill.getLabourCess1Percent() == null) {
            bill.setLabourCess1Percent(pctOf(gross, cessRate));
        }
        if (bill.getCgst1Percent() == null) {
            bill.setCgst1Percent(pctOf(netBill, cgstTdsRate));
        }
        if (bill.getSgst1Percent() == null) {
            bill.setSgst1Percent(pctOf(netBill, sgstTdsRate));
        }
        if (bill.getNetPayment() == null) {
            BigDecimal totalDeductions = safeAmount(bill.getRm5Percent())
                    .add(safeAmount(bill.getTds2Percent()))
                    .add(safeAmount(bill.getLabourCess1Percent()))
                    .add(safeAmount(bill.getCgst1Percent()))
                    .add(safeAmount(bill.getSgst1Percent()))
                    .add(safeAmount(bill.getWithheldAmount()))
                    .add(safeAmount(bill.getLiquidityDamage()));
            bill.setNetPayment(gross.subtract(totalDeductions).setScale(0, RoundingMode.HALF_UP));
        }
        bill.setTotalAmountOfCurrentRaBill(gross);
        bill.setTotalRaBillAmount(gross);
    }

    private BigDecimal pctOf(BigDecimal base, BigDecimal ratePercent) {
        return base.multiply(ratePercent).divide(HUNDRED, 0, RoundingMode.HALF_UP);
    }

    private Project findProjectOrThrow(Long projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found with id: " + projectId));
    }

    private int resolveNextSequence(Integer requestedSeq, List<RaBill> existing) {
        if (requestedSeq != null && requestedSeq > 0) {
            return requestedSeq;
        }
        int maxSeq = existing.size();
        for (RaBill b : existing) {
            if (b.getBillSequenceNo() != null && b.getBillSequenceNo() > maxSeq) {
                maxSeq = b.getBillSequenceNo();
            }
        }
        return maxSeq + 1;
    }

    private String resolveNameOfWork(Project project) {
        if (project == null) {
            return "";
        }
        if (hasText(project.getNoticeNo())) {
            return project.getNoticeNo();
        }
        if (hasText(project.getPackageNo())) {
            return project.getPackageNo();
        }
        return project.getNameOfWork() != null ? project.getNameOfWork() : "";
    }

    private BigDecimal resolveBillGross(RaBill bill) {
        if (bill.getGrossBillAmount() != null) {
            return bill.getGrossBillAmount();
        }
        if (bill.getTotalAmountOfCurrentRaBill() != null) {
            return bill.getTotalAmountOfCurrentRaBill();
        }
        return bill.getTotalRaBillAmount();
    }

    private BigDecimal safeAmount(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private boolean matchesStatus(RaBill bill, String status) {
        if (!hasText(status)) {
            return true;
        }
        return bill.getStatus() != null && bill.getStatus().equalsIgnoreCase(status.trim());
    }

    private boolean matchesSearch(RaBill bill, String search) {
        if (!hasText(search)) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ENGLISH);
        Project p = bill.getProject();
        return containsIgnoreCase(bill.getRaBillNumber(), needle)
                || containsIgnoreCase(bill.getNameOfAgency(), needle)
                || containsIgnoreCase(bill.getBillCheckPersonName(), needle)
                || containsIgnoreCase(bill.getSitePossessionCsNo(), needle)
                || containsIgnoreCase(bill.getNameOfWorkSnapshot(), needle)
                || (p != null && containsIgnoreCase(p.getTenderId(), needle))
                || (p != null && containsIgnoreCase(p.getNoticeNo(), needle))
                || (p != null && containsIgnoreCase(p.getNameOfWork(), needle));
    }

    private boolean containsIgnoreCase(String field, String needle) {
        return field != null && field.toLowerCase(Locale.ENGLISH).contains(needle);
    }

    private void deleteStoredFileIfExists(String pathStr) {
        if (!hasText(pathStr)) {
            return;
        }
        if (s3StorageService.isS3Reference(pathStr)) {
            s3StorageService.deleteObject(s3StorageService.extractKey(pathStr));
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(pathStr).normalize());
        } catch (IOException ignored) {
            // Keep database operation resilient if an old file was already removed from disk
        }
    }

    public static String formatOrdinalBillLabel(int seq, boolean isFinal) {
        String suffix = getOrdinalSuffix(seq);
        if (isFinal) {
            return seq + suffix + " & Final Bill";
        }
        return seq + suffix + " RA Bill";
    }

    private static String getOrdinalSuffix(int n) {
        int mod100 = n % 100;
        if (mod100 >= 11 && mod100 <= 13) {
            return "th";
        }
        return switch (n % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
    }
}
