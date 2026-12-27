package com.krs.backend.services;

import com.krs.backend.models.Approval;
import com.krs.backend.models.NewTender;
import com.krs.backend.models.Project;
import com.krs.backend.models.RaBill;
import com.krs.backend.repositories.ApprovalRepository;
import com.krs.backend.repositories.NewTenderRepository;
import com.krs.backend.repositories.ProjectDocumentRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.repositories.RaBillRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class NewTenderService {

    public static final String RESULT_PENDING = "Result Pending";
    public static final String RESULT_AWARDED = "Awarded";
    public static final String RESULT_NOT_AWARDED = "Not Awarded";
    public static final String EMD_PENDING = "Pending";
    public static final String EMD_RELEASED = "Released";
    public static final String EMD_NA = "NA";

    private final NewTenderRepository newTenderRepository;
    private final ProjectRepository projectRepository;
    private final RaBillRepository raBillRepository;
    private final ApprovalRepository approvalRepository;
    private final ProjectDocumentRepository projectDocumentRepository;
    private final DepositService depositService;
    private final DepartmentMasterService departmentMasterService;
    private final RelatedToMasterService relatedToMasterService;
    private final RefPersonMasterService refPersonMasterService;

    @Value("${app.messages.validation.department-required:Department Name is required to save the project.}")
    private String departmentRequiredMsg;

    @Value("${app.messages.validation.tender-id-required:Tender ID is required to save the project.}")
    private String tenderIdRequiredMsg;

    @Value("${app.messages.validation.emd-release-date-required:EMD Release Date is required when EMD Status is Released.}")
    private String emdReleaseDateRequiredMsg;

    @Value("${app.messages.validation.tender-not-found:Tender record not found.}")
    private String tenderNotFoundMsg;

    @Value("${app.messages.validation.tender-already-awarded:This tender has already been awarded and moved to Projects.}")
    private String alreadyAwardedMsg;

    @Value("${app.messages.validation.tender-id-duplicate:Tender ID '%s' already exists. Tender ID must be unique.}")
    private String tenderIdDuplicateMsg;

    public NewTenderService(
            NewTenderRepository newTenderRepository,
            ProjectRepository projectRepository,
            RaBillRepository raBillRepository,
            ApprovalRepository approvalRepository,
            ProjectDocumentRepository projectDocumentRepository,
            DepositService depositService,
            DepartmentMasterService departmentMasterService,
            RelatedToMasterService relatedToMasterService,
            RefPersonMasterService refPersonMasterService
    ) {
        this.newTenderRepository = newTenderRepository;
        this.projectRepository = projectRepository;
        this.raBillRepository = raBillRepository;
        this.approvalRepository = approvalRepository;
        this.projectDocumentRepository = projectDocumentRepository;
        this.depositService = depositService;
        this.departmentMasterService = departmentMasterService;
        this.relatedToMasterService = relatedToMasterService;
        this.refPersonMasterService = refPersonMasterService;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAllWithSummary() {
        List<NewTender> list = newTenderRepository.findAllByOrderByIdDesc();
        resolveDisplayNames(list);

        long totalFilled = list.size();
        long awarded = 0L;
        long notAwarded = 0L;
        long pending = 0L;
        long notAwardedEmdPendingCount = 0L;
        BigDecimal notAwardedEmdPendingAmount = BigDecimal.ZERO;

        for (NewTender t : list) {
            String res = t.getTenderResult() != null ? t.getTenderResult() : RESULT_PENDING;
            String emdStatus = t.getEmdStatus() != null ? t.getEmdStatus() : EMD_PENDING;
            if (RESULT_AWARDED.equalsIgnoreCase(res)) {
                awarded++;
            } else if (RESULT_NOT_AWARDED.equalsIgnoreCase(res)) {
                notAwarded++;
                if (EMD_PENDING.equalsIgnoreCase(emdStatus)) {
                    notAwardedEmdPendingCount++;
                    notAwardedEmdPendingAmount = notAwardedEmdPendingAmount.add(safe(t.getEmdAmt()));
                }
            } else {
                pending++;
            }
        }

        BigDecimal awardPct = BigDecimal.ZERO;
        if (totalFilled > 0) {
            awardPct = BigDecimal.valueOf(awarded)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(totalFilled), 2, RoundingMode.HALF_UP);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalFilled", totalFilled);
        summary.put("awarded", awarded);
        summary.put("notAwarded", notAwarded);
        summary.put("resultPending", pending);
        summary.put("awardPercentage", awardPct);
        summary.put("notAwardedEmdPendingCount", notAwardedEmdPendingCount);
        summary.put("notAwardedEmdPendingAmount", notAwardedEmdPendingAmount);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", list);
        response.put("summary", summary);
        return response;
    }

    @Transactional
    public NewTender createTender(NewTender incoming) {
        validateAndNormalize(incoming);
        NewTender saved = newTenderRepository.save(incoming);
        if (RESULT_AWARDED.equalsIgnoreCase(saved.getTenderResult()) && saved.getAwardedProjectId() == null) {
            promoteToProjectInternal(saved);
        }
        return saved;
    }

    @Transactional
    public NewTender updateTender(Long id, NewTender incoming) {
        NewTender existing = newTenderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(tenderNotFoundMsg));

        validateAndNormalize(incoming);
        if (existing.getAwardedProjectId() != null) {
            incoming.setTenderResult(RESULT_AWARDED);
            incoming.setOurPosition(null);
        }
        copyFields(existing, incoming);
        NewTender saved = newTenderRepository.save(existing);

        if (RESULT_AWARDED.equalsIgnoreCase(saved.getTenderResult()) && saved.getAwardedProjectId() == null) {
            promoteToProjectInternal(saved);
        }
        return saved;
    }

    @Transactional
    public Map<String, Object> awardAndMoveToProject(Long id) {
        NewTender tender = newTenderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(tenderNotFoundMsg));
        if (tender.getAwardedProjectId() != null) {
            throw new IllegalArgumentException(alreadyAwardedMsg);
        }
        tender.setTenderResult(RESULT_AWARDED);
        tender.setOurPosition(null);
        boolean restored = tender.getSavedProjectId() != null && projectRepository.findById(tender.getSavedProjectId()).isPresent();
        Project project = promoteToProjectInternal(tender);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("tender", tender);
        response.put("projectId", project.getId());
        response.put("restored", restored);
        response.put("message", restored
                ? "Tender re-awarded and restored to Projects with all previously saved data!"
                : "Tender marked as Awarded and moved to Projects successfully.");
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getRollbackPreview(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found."));

        List<RaBill> bills = raBillRepository.findByProjectIdOrderByBillSequenceNoAscIdAsc(projectId);
        List<Approval> approvals = approvalRepository.findByProjectId(projectId);
        int docCount = projectDocumentRepository.findByProjectIdAndIsActiveTrueOrderByUploadedDateDesc(projectId).size();
        int locCount = project.getLocations() != null ? project.getLocations().size() : 0;

        BigDecimal totalGrossBills = bills.stream().map(b -> safe(b.getGrossBillAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalApprovals = approvals.stream().map(a -> safe(a.getAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal sdAmt = safe(project.getSecurityDepositAmount());
        BigDecimal rmBilled = bills.stream().map(b -> safe(b.getRm5Percent())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal rmEntered = safe(project.getRmFirstAmount()).add(safe(project.getRmLastAmount()));
        BigDecimal rmAmt = rmEntered.compareTo(BigDecimal.ZERO) > 0 ? rmEntered : rmBilled;

        List<String> warnings = new ArrayList<>();
        if (!bills.isEmpty()) {
            warnings.add(bills.size() + " RA Bill(s) (Total Gross: ₹" + formatInr(totalGrossBills) + ")");
        }
        if (!approvals.isEmpty()) {
            warnings.add(approvals.size() + " Approval / Additional Amount entry(ies) (Total: ₹" + formatInr(totalApprovals) + ")");
        }
        if (sdAmt.compareTo(BigDecimal.ZERO) > 0) {
            warnings.add("Security Deposit (SD): ₹" + formatInr(sdAmt));
        }
        if (rmAmt.compareTo(BigDecimal.ZERO) > 0) {
            warnings.add("Retention Money (RM): ₹" + formatInr(rmAmt));
        }
        if (locCount > 0) {
            warnings.add(locCount + " Location sub-site(s)");
        }
        if (docCount > 0) {
            warnings.add(docCount + " Uploaded document(s)");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectId", projectId);
        result.put("tenderId", project.getTenderId());
        result.put("hasProjectData", !warnings.isEmpty());
        result.put("warnings", warnings);
        return result;
    }

    @Transactional
    public Map<String, Object> rollbackProjectToNewTender(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found."));

        NewTender tender = findLinkedTender(project)
                .orElseGet(NewTender::new);

        copyTenderFieldsFromProject(tender, project);
        tender.setTenderResult(RESULT_PENDING);
        tender.setOurPosition(null);
        tender.setAwardedProjectId(null);
        tender.setSavedProjectId(project.getId());
        NewTender savedTender = newTenderRepository.save(tender);

        // Keep all project data safely archived without deleting bills, approvals, SD/RM, locations, or docs
        project.setArchivedToNewTender(true);
        project.setSourceNewTenderId(savedTender.getId());
        projectRepository.save(project);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("tenderId", savedTender.getId());
        result.put("message", "Project moved back to New Tender. All existing project data is safely preserved if you award it again.");
        return result;
    }

    @Transactional
    public void deleteTender(Long id) {
        NewTender tender = newTenderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(tenderNotFoundMsg));
        newTenderRepository.delete(tender);
    }

    private Optional<NewTender> findLinkedTender(Project project) {
        if (project.getSourceNewTenderId() != null) {
            Optional<NewTender> bySource = newTenderRepository.findById(project.getSourceNewTenderId());
            if (bySource.isPresent()) {
                return bySource;
            }
        }
        Optional<NewTender> byAwarded = newTenderRepository.findByAwardedProjectId(project.getId());
        if (byAwarded.isPresent()) {
            return byAwarded;
        }
        return newTenderRepository.findBySavedProjectId(project.getId());
    }

    private Project promoteToProjectInternal(NewTender tender) {
        // Req 6: Restore previously rolled-back project with all its saved bills/approvals/SD/RM intact
        if (tender.getSavedProjectId() != null) {
            Optional<Project> archivedOpt = projectRepository.findById(tender.getSavedProjectId());
            if (archivedOpt.isPresent()) {
                Project restored = archivedOpt.get();
                copyTenderFieldsToProject(restored, tender);
                restored.setArchivedToNewTender(false);
                restored.setSourceNewTenderId(tender.getId());
                Project saved = projectRepository.save(restored);
                depositService.syncFromProject(saved);

                tender.setAwardedProjectId(saved.getId());
                tender.setSavedProjectId(saved.getId());
                newTenderRepository.save(tender);
                return saved;
            }
        }

        if (projectRepository.existsByTenderId(tender.getTenderId())) {
            throw new IllegalArgumentException(String.format(tenderIdDuplicateMsg, tender.getTenderId()));
        }

        Project project = Project.builder()
                .workAwardedStatus("Running")
                .status("Running")
                .withheldStatus("Not Released")
                .sdReleased(false)
                .archivedToNewTender(false)
                .sourceNewTenderId(tender.getId())
                .build();
        copyTenderFieldsToProject(project, tender);

        Project savedProject = projectRepository.save(project);
        depositService.syncFromProject(savedProject);

        tender.setAwardedProjectId(savedProject.getId());
        tender.setSavedProjectId(savedProject.getId());
        newTenderRepository.save(tender);
        return savedProject;
    }

    private void copyTenderFieldsToProject(Project project, NewTender tender) {
        project.setDepartmentName(tender.getDepartmentName());
        project.setDateOfSub(tender.getDateOfSub());
        project.setPackageNo(tender.getPackageNo());
        project.setNoticeNo(tender.getNoticeNo());
        project.setTenderId(tender.getTenderId());
        project.setNameOfWork(tender.getNameOfWork());
        project.setRelatedTo(tender.getRelatedTo());
        project.setRefPerson(tender.getRefPerson());
        project.setTenderFeeNo(tender.getTenderFeeNo());
        project.setTenderFee(tender.getTenderFee());
        project.setTfDdInFavourOf(tender.getTfDdInFavourOf());
        project.setEmdNo(tender.getEmdNo());
        project.setEmdAmt(tender.getEmdAmt());
        project.setEmdDdInFavourOf(tender.getEmdDdInFavourOf());
        project.setEmdStatus(tender.getEmdStatus());
        project.setEmdValidityDate(tender.getEmdValidityDate());
        project.setEmdReleaseDate(tender.getEmdReleaseDate());
        project.setEmdReturnStatus(tender.getEmdStatus());
        project.setEstimatedTenderCost(tender.getEstimatedTenderCost());
        project.setTenderedCost(tender.getTenderedCost());
        project.setAboveBelowPercentage(tender.getAboveBelowPercentage());
        project.setRemarks(tender.getRemarks());
    }

    private void copyTenderFieldsFromProject(NewTender tender, Project project) {
        tender.setDepartmentName(project.getDepartmentName());
        tender.setDateOfSub(project.getDateOfSub());
        tender.setPackageNo(project.getPackageNo());
        tender.setNoticeNo(project.getNoticeNo());
        tender.setTenderId(project.getTenderId());
        tender.setNameOfWork(project.getNameOfWork());
        tender.setRelatedTo(project.getRelatedTo());
        tender.setRefPerson(project.getRefPerson());
        tender.setTenderFeeNo(project.getTenderFeeNo());
        tender.setTenderFee(project.getTenderFee());
        tender.setTfDdInFavourOf(project.getTfDdInFavourOf());
        tender.setEmdNo(project.getEmdNo());
        tender.setEmdAmt(project.getEmdAmt());
        tender.setEmdDdInFavourOf(project.getEmdDdInFavourOf());
        tender.setEmdStatus(project.getEmdStatus() != null ? project.getEmdStatus() : EMD_PENDING);
        tender.setEmdValidityDate(project.getEmdValidityDate());
        tender.setEmdReleaseDate(project.getEmdReleaseDate());
        tender.setEstimatedTenderCost(project.getEstimatedTenderCost());
        tender.setTenderedCost(project.getTenderedCost());
        tender.setAboveBelowPercentage(project.getAboveBelowPercentage());
        tender.setRemarks(project.getRemarks());
    }

    private void validateAndNormalize(NewTender tender) {
        if (tender.getDepartmentName() == null || tender.getDepartmentName().trim().isEmpty()) {
            throw new IllegalArgumentException(departmentRequiredMsg);
        }
        if (tender.getTenderId() == null || tender.getTenderId().trim().isEmpty()) {
            throw new IllegalArgumentException(tenderIdRequiredMsg);
        }
        tender.setDepartmentName(tender.getDepartmentName().trim());
        tender.setTenderId(tender.getTenderId().trim());

        String emdStatus = tender.getEmdStatus() != null ? tender.getEmdStatus().trim() : EMD_PENDING;
        if (EMD_NA.equalsIgnoreCase(emdStatus)) {
            tender.setEmdStatus(EMD_NA);
            tender.setEmdValidityDate(null);
            tender.setEmdReleaseDate(null);
        } else if (EMD_RELEASED.equalsIgnoreCase(emdStatus)) {
            if (tender.getEmdReleaseDate() == null) {
                throw new IllegalArgumentException(emdReleaseDateRequiredMsg);
            }
            tender.setEmdStatus(EMD_RELEASED);
        } else {
            tender.setEmdStatus(EMD_PENDING);
            tender.setEmdReleaseDate(null);
        }

        String result = tender.getTenderResult() != null ? tender.getTenderResult().trim() : RESULT_PENDING;
        tender.setTenderResult(result);
        if (!RESULT_NOT_AWARDED.equalsIgnoreCase(result)) {
            tender.setOurPosition(null);
        }
    }

    private void copyFields(NewTender target, NewTender source) {
        target.setDepartmentName(source.getDepartmentName());
        target.setDateOfSub(source.getDateOfSub());
        target.setPackageNo(source.getPackageNo());
        target.setNoticeNo(source.getNoticeNo());
        target.setTenderId(source.getTenderId());
        target.setNameOfWork(source.getNameOfWork());
        target.setRelatedTo(source.getRelatedTo());
        target.setRefPerson(source.getRefPerson());
        target.setTenderFeeNo(source.getTenderFeeNo());
        target.setTenderFee(source.getTenderFee());
        target.setTfDdInFavourOf(source.getTfDdInFavourOf());
        target.setEmdNo(source.getEmdNo());
        target.setEmdAmt(source.getEmdAmt());
        target.setEmdDdInFavourOf(source.getEmdDdInFavourOf());
        target.setEmdStatus(source.getEmdStatus());
        target.setEmdValidityDate(source.getEmdValidityDate());
        target.setEmdReleaseDate(source.getEmdReleaseDate());
        target.setEstimatedTenderCost(source.getEstimatedTenderCost());
        target.setTenderedCost(source.getTenderedCost());
        target.setAboveBelowPercentage(source.getAboveBelowPercentage());
        target.setTenderResult(source.getTenderResult());
        target.setOurPosition(source.getOurPosition());
        target.setRemarks(source.getRemarks());
    }

    private void resolveDisplayNames(List<NewTender> list) {
        if (list == null || list.isEmpty()) {
            return;
        }
        Map<String, String> deptMap = departmentMasterService.getAllDepartmentMasters().stream()
                .filter(d -> d != null && d.getId() != null && d.getName() != null)
                .collect(Collectors.toMap(d -> d.getId().toString(), d -> d.getName(), (a, b) -> a));
        Map<String, String> relMap = relatedToMasterService.getAllRelatedToMasters().stream()
                .filter(r -> r != null && r.getId() != null && r.getName() != null)
                .collect(Collectors.toMap(r -> r.getId().toString(), r -> r.getName(), (a, b) -> a));
        Map<String, String> refMap = refPersonMasterService.getAllRefPersonMasters().stream()
                .filter(r -> r != null && r.getId() != null && r.getName() != null)
                .collect(Collectors.toMap(r -> r.getId().toString(), r -> r.getName(), (a, b) -> a));

        for (NewTender t : list) {
            if (t.getDepartmentName() != null) {
                t.setDepartmentName(deptMap.getOrDefault(t.getDepartmentName().trim(), t.getDepartmentName()));
            }
            if (t.getRelatedTo() != null) {
                t.setRelatedTo(relMap.getOrDefault(t.getRelatedTo().trim(), t.getRelatedTo()));
            }
            if (t.getRefPerson() != null) {
                t.setRefPerson(refMap.getOrDefault(t.getRefPerson().trim(), t.getRefPerson()));
            }
        }
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private String formatInr(BigDecimal value) {
        return safe(value).setScale(0, RoundingMode.HALF_UP).toPlainString();
    }
}
