package com.krs.backend.services;

import com.krs.backend.models.NewTender;
import com.krs.backend.models.Project;
import com.krs.backend.repositories.NewTenderRepository;
import com.krs.backend.repositories.ProjectRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class NewTenderService {

    public static final String RESULT_PENDING = "Result Pending";
    public static final String RESULT_AWARDED = "Awarded";
    public static final String RESULT_NOT_AWARDED = "Not Awarded";
    public static final String EMD_RELEASED = "Released";
    public static final String EMD_NA = "NA";

    private final NewTenderRepository newTenderRepository;
    private final ProjectRepository projectRepository;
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
            DepositService depositService,
            DepartmentMasterService departmentMasterService,
            RelatedToMasterService relatedToMasterService,
            RefPersonMasterService refPersonMasterService
    ) {
        this.newTenderRepository = newTenderRepository;
        this.projectRepository = projectRepository;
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

        for (NewTender t : list) {
            String res = t.getTenderResult() != null ? t.getTenderResult() : RESULT_PENDING;
            if (RESULT_AWARDED.equalsIgnoreCase(res)) {
                awarded++;
            } else if (RESULT_NOT_AWARDED.equalsIgnoreCase(res)) {
                notAwarded++;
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
        Project createdProject = promoteToProjectInternal(tender);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("tender", tender);
        response.put("projectId", createdProject.getId());
        response.put("message", "Tender marked as Awarded and moved to Projects successfully.");
        return response;
    }

    @Transactional
    public void deleteTender(Long id) {
        NewTender tender = newTenderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(tenderNotFoundMsg));
        newTenderRepository.delete(tender);
    }

    private Project promoteToProjectInternal(NewTender tender) {
        if (projectRepository.existsByTenderId(tender.getTenderId())) {
            throw new IllegalArgumentException(String.format(tenderIdDuplicateMsg, tender.getTenderId()));
        }
        Project project = Project.builder()
                .departmentName(tender.getDepartmentName())
                .dateOfSub(tender.getDateOfSub())
                .packageNo(tender.getPackageNo())
                .noticeNo(tender.getNoticeNo())
                .tenderId(tender.getTenderId())
                .nameOfWork(tender.getNameOfWork())
                .relatedTo(tender.getRelatedTo())
                .refPerson(tender.getRefPerson())
                .tenderFeeNo(tender.getTenderFeeNo())
                .tenderFee(tender.getTenderFee())
                .tfDdInFavourOf(tender.getTfDdInFavourOf())
                .emdNo(tender.getEmdNo())
                .emdAmt(tender.getEmdAmt())
                .emdDdInFavourOf(tender.getEmdDdInFavourOf())
                .emdStatus(tender.getEmdStatus())
                .emdValidityDate(tender.getEmdValidityDate())
                .emdReleaseDate(tender.getEmdReleaseDate())
                .emdReturnStatus(tender.getEmdStatus())
                .estimatedTenderCost(tender.getEstimatedTenderCost())
                .tenderedCost(tender.getTenderedCost())
                .aboveBelowPercentage(tender.getAboveBelowPercentage())
                .workAwardedStatus("Running")
                .status("Running")
                .withheldStatus("Not Released")
                .remarks(tender.getRemarks())
                .build();

        Project savedProject = projectRepository.save(project);
        depositService.syncFromProject(savedProject);

        tender.setAwardedProjectId(savedProject.getId());
        newTenderRepository.save(tender);
        return savedProject;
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

        String emdStatus = tender.getEmdStatus() != null ? tender.getEmdStatus().trim() : "Pending";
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
            tender.setEmdStatus("Pending");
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
}
