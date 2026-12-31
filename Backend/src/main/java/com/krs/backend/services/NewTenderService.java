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
import com.krs.backend.utils.AppTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
    public static final String SUBMISSION_NOT_SUBMITTED = "Not Submitted";
    public static final String SUBMISSION_SUBMITTED = "Submitted";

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

    @Value("${app.messages.validation.tender-submitted-on-required:Submitted On date is required when Submission Status is Submitted.}")
    private String submittedOnRequiredMsg;

    @Value("${app.messages.validation.tender-result-requires-submission:Tender Result can only be selected after Submission Status is set to Submitted.}")
    private String resultRequiresSubmissionMsg;

    @Value("${app.messages.validation.tender-award-requires-submission:Mark this tender as Submitted before awarding it to Projects.}")
    private String awardRequiresSubmissionMsg;

    @Value("${app.tender-reminder.days-window:7}")
    private int reminderDaysWindow;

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
        List<NewTender> allTenders = newTenderRepository.findAllByOrderByIdDesc();
        resolveDisplayNames(allTenders);

        long totalEntries = allTenders.size();
        long submittedCount = 0L;
        long notSubmittedCount = 0L;
        long awarded = 0L;
        long notAwarded = 0L;
        long pending = 0L;
        long movedToProjectsCount = 0L;
        long notAwardedEmdPendingCount = 0L;
        BigDecimal notAwardedEmdPendingAmount = BigDecimal.ZERO;

        List<NewTender> visibleList = new ArrayList<>();

        for (NewTender t : allTenders) {
            boolean isSubmitted = SUBMISSION_SUBMITTED.equalsIgnoreCase(t.getSubmissionStatus());
            boolean isMoved = t.getAwardedProjectId() != null;
            String res = t.getTenderResult() != null ? t.getTenderResult() : RESULT_PENDING;
            String emdStatus = t.getEmdStatus() != null ? t.getEmdStatus() : EMD_PENDING;

            // Count ALL submitted tenders (including moved) in Total Tenders Filled, Awarded & Award %
            if (isSubmitted) {
                submittedCount++;
                if (RESULT_AWARDED.equalsIgnoreCase(res)) {
                    awarded++;
                } else if (RESULT_NOT_AWARDED.equalsIgnoreCase(res)) {
                    notAwarded++;
                } else {
                    pending++;
                }
            } else {
                notSubmittedCount++;
            }

            if (isMoved) {
                movedToProjectsCount++;
                // List 4 Req 3: Hide moved tenders from New Tender list & exclude their EMD from New Tender totals/filters
                continue;
            }

            visibleList.add(t);
            if (RESULT_NOT_AWARDED.equalsIgnoreCase(res) && EMD_PENDING.equalsIgnoreCase(emdStatus)) {
                notAwardedEmdPendingCount++;
                notAwardedEmdPendingAmount = notAwardedEmdPendingAmount.add(safe(t.getEmdAmt()));
            }
        }

        // List 3 Req 2: Count only Submitted tenders in Total Tenders Filled and Award %
        BigDecimal awardPct = BigDecimal.ZERO;
        if (submittedCount > 0) {
            awardPct = BigDecimal.valueOf(awarded)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(submittedCount), 2, RoundingMode.HALF_UP);
        }

        List<Map<String, Object>> reminders = buildSubmissionReminders(visibleList, false, AppTime.IST_ZONE);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalEntries", totalEntries);
        summary.put("totalFilled", submittedCount);
        summary.put("notSubmittedCount", notSubmittedCount);
        summary.put("awarded", awarded);
        summary.put("movedToProjectsCount", movedToProjectsCount);
        summary.put("notAwarded", notAwarded);
        summary.put("resultPending", pending);
        summary.put("awardPercentage", awardPct);
        summary.put("notAwardedEmdPendingCount", notAwardedEmdPendingCount);
        summary.put("notAwardedEmdPendingAmount", notAwardedEmdPendingAmount);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", visibleList);
        response.put("summary", summary);
        response.put("reminders", reminders);
        return response;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getSubmissionReminders() {
        return getSubmissionReminders(false, AppTime.IST_ZONE);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getSubmissionReminders(boolean includeAll) {
        return getSubmissionReminders(includeAll, AppTime.IST_ZONE);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getSubmissionReminders(boolean includeAll, ZoneId userZone) {
        ZoneId effectiveZone = AppTime.IST_ZONE;
        List<NewTender> list = newTenderRepository.findAllByOrderByIdDesc().stream()
                .filter(t -> t.getAwardedProjectId() == null)
                .toList();
        resolveDisplayNames(list);
        return buildSubmissionReminders(list, includeAll, effectiveZone);
    }

    /**
     * OOM-safe bounded submission reminders loader for AI queries at very large table sizes.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getSubmissionRemindersBounded(ZoneId userZone, int maxItems) {
        ZoneId effectiveZone = AppTime.IST_ZONE;
        int cap = Math.min(Math.max(maxItems, 1), 50);
        List<NewTender> list = newTenderRepository.findUpcomingNotSubmittedBounded(
                org.springframework.data.domain.PageRequest.of(0, cap)
        );
        resolveDisplayNames(list);
        return buildSubmissionReminders(list, true, effectiveZone);
    }

    @Transactional(readOnly = true)
    public List<NewTender> getFilteredTenders(String resultFilter, String emdFilter, String search) {
        List<NewTender> list = newTenderRepository.findAllByOrderByIdDesc().stream()
                .filter(t -> t.getAwardedProjectId() == null)
                .toList();
        resolveDisplayNames(list);
        return filterTenders(list, resultFilter, emdFilter, search);
    }

    public List<NewTender> filterTenders(List<NewTender> list, String resultFilter, String emdFilter, String search) {
        String rf = resultFilter != null ? resultFilter.trim() : "ALL";
        String ef = emdFilter != null ? emdFilter.trim() : "ALL";
        String q = search != null ? search.trim().toLowerCase(Locale.ENGLISH) : "";

        List<NewTender> result = new ArrayList<>();
        for (NewTender t : list) {
            if (!matchesResultFilter(t, rf)) {
                continue;
            }
            if (!matchesEmdFilter(t, ef)) {
                continue;
            }
            if (!matchesSearch(t, q)) {
                continue;
            }
            result.add(t);
        }
        return result;
    }

    private boolean matchesResultFilter(NewTender t, String rf) {
        if (rf.isEmpty() || "ALL".equalsIgnoreCase(rf)) {
            return true;
        }
        String res = t.getTenderResult() != null ? t.getTenderResult() : RESULT_PENDING;
        String emdSt = t.getEmdStatus() != null ? t.getEmdStatus() : EMD_PENDING;
        if ("NOT_AWARDED_EMD_PENDING".equalsIgnoreCase(rf)) {
            return RESULT_NOT_AWARDED.equalsIgnoreCase(res) && EMD_PENDING.equalsIgnoreCase(emdSt);
        }
        return res.equalsIgnoreCase(rf);
    }

    private boolean matchesEmdFilter(NewTender t, String ef) {
        if (ef.isEmpty() || "ALL".equalsIgnoreCase(ef)) {
            return true;
        }
        String emdSt = t.getEmdStatus() != null ? t.getEmdStatus() : EMD_PENDING;
        return emdSt.equalsIgnoreCase(ef);
    }

    private boolean matchesSearch(NewTender t, String q) {
        if (q.isEmpty()) {
            return true;
        }
        return containsIgnoreCase(t.getTenderId(), q)
                || containsIgnoreCase(t.getDepartmentName(), q)
                || containsIgnoreCase(t.getPackageNo(), q)
                || containsIgnoreCase(t.getNoticeNo(), q)
                || containsIgnoreCase(t.getNameOfWork(), q)
                || containsIgnoreCase(t.getOurPosition(), q)
                || containsIgnoreCase(t.getSubmissionStatus(), q);
    }

    private boolean containsIgnoreCase(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ENGLISH).contains(needle);
    }

    private List<Map<String, Object>> buildSubmissionReminders(List<NewTender> list, boolean includeAll, ZoneId userZone) {
        LocalDateTime now = AppTime.nowDateTime();
        java.time.LocalDate today = now.toLocalDate();
        List<Map<String, Object>> reminders = new ArrayList<>();

        for (NewTender t : list) {
            if (SUBMISSION_SUBMITTED.equalsIgnoreCase(t.getSubmissionStatus())) {
                continue;
            }
            LocalDateTime lastDt = t.getLastSubmissionDatetime();
            if (lastDt == null) {
                if (includeAll) {
                    reminders.add(buildNoDateSubmissionItem(t));
                }
                continue;
            }

            Duration duration = Duration.between(now, lastDt);
            long totalSeconds = duration.getSeconds();
            long totalMinutes = totalSeconds < 0 ? Math.min(-1L, totalSeconds / 60L) : (totalSeconds / 60L);
            long absMinutes = Math.abs(totalMinutes);
            long days = absMinutes / (60 * 24);
            long hours = (absMinutes % (60 * 24)) / 60;
            long minutes = absMinutes % 60;

            boolean isOverdue = totalSeconds < 0;
            boolean isLastDayToday = !isOverdue && lastDt.toLocalDate().equals(today);
            boolean isDueIn7Days = !isOverdue && totalSeconds <= reminderDaysWindow * 24L * 3600L;
            long signedDaysCeil = isOverdue ? -((absMinutes + 1439) / 1440) : (totalMinutes / 1440);

            if (!includeAll && !isOverdue && !isDueIn7Days) {
                continue;
            }

            String level = resolveReminderLevel(isOverdue, isLastDayToday, isDueIn7Days, totalMinutes);
            String timeLeftText = isLastDayToday
                    ? "Last Day Today (" + formatSpan(days, hours, minutes) + " left)"
                    : formatSubmissionTimeLeft(isOverdue, days, hours, minutes);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", t.getId());
            item.put("tenderId", t.getTenderId());
            item.put("packageNo", t.getPackageNo());
            item.put("noticeNo", t.getNoticeNo());
            item.put("packageOrNotice", resolvePackageOrNotice(t));
            item.put("tenderName", resolveTenderDisplayName(t));
            item.put("departmentName", t.getDepartmentName());
            item.put("submissionStatus", t.getSubmissionStatus() != null ? t.getSubmissionStatus() : SUBMISSION_NOT_SUBMITTED);
            item.put("lastSubmissionDatetime", lastDt);
            item.put("minutesLeft", totalMinutes);
            item.put("daysLeft", signedDaysCeil);
            item.put("overdue", isOverdue);
            item.put("lastDayToday", isLastDayToday);
            item.put("dueIn7Days", isDueIn7Days);
            item.put("level", level);
            item.put("timeLeftText", timeLeftText);
            reminders.add(item);
        }

        // Nearest date first; rows without a last date appear at the end
        reminders.sort(Comparator.comparingLong(m -> ((Number) m.getOrDefault("minutesLeft", Long.MAX_VALUE)).longValue()));
        return reminders;
    }

    private Map<String, Object> buildNoDateSubmissionItem(NewTender t) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", t.getId());
        item.put("tenderId", t.getTenderId());
        item.put("packageNo", t.getPackageNo());
        item.put("noticeNo", t.getNoticeNo());
        item.put("packageOrNotice", resolvePackageOrNotice(t));
        item.put("tenderName", resolveTenderDisplayName(t));
        item.put("departmentName", t.getDepartmentName());
        item.put("submissionStatus", t.getSubmissionStatus() != null ? t.getSubmissionStatus() : SUBMISSION_NOT_SUBMITTED);
        item.put("lastSubmissionDatetime", null);
        item.put("minutesLeft", Long.MAX_VALUE);
        item.put("daysLeft", null);
        item.put("overdue", false);
        item.put("lastDayToday", false);
        item.put("dueIn7Days", false);
        item.put("level", "NO_DATE");
        item.put("timeLeftText", "Last date not set");
        return item;
    }

    private String resolvePackageOrNotice(NewTender t) {
        if (t.getPackageNo() != null && !t.getPackageNo().isBlank()) {
            return t.getPackageNo().trim();
        }
        if (t.getNoticeNo() != null && !t.getNoticeNo().isBlank()) {
            return t.getNoticeNo().trim();
        }
        return null;
    }

    private String resolveReminderLevel(boolean isOverdue, boolean isLastDayToday, boolean isDueIn7Days, long totalMinutes) {
        if (isOverdue) {
            return "OVERDUE";
        }
        if (isLastDayToday) {
            return "LAST_DAY_TODAY";
        }
        if (totalMinutes <= 24L * 60L) {
            return "DUE_1D";
        }
        if (totalMinutes <= 3L * 24L * 60L) {
            return "DUE_3D";
        }
        if (isDueIn7Days) {
            return "DUE_7D";
        }
        return "UPCOMING";
    }

    private String formatSpan(long days, long hours, long minutes) {
        if (days > 0) {
            return days + "d " + hours + "h";
        }
        if (hours > 0) {
            if (minutes > 0) {
                return hours + " hrs " + minutes + "m";
            }
            return hours == 1 ? "1 hr" : hours + " hrs";
        }
        return Math.max(1, minutes) + "m";
    }

    private String formatSubmissionTimeLeft(boolean isOverdue, long days, long hours, long minutes) {
        String clean = formatSpan(days, hours, minutes);
        if (isOverdue) {
            return "Submission Date Over (" + clean + " late)";
        }
        return clean + " left";
    }

    private String resolveTenderDisplayName(NewTender t) {
        if (t.getNameOfWork() != null && !t.getNameOfWork().isBlank()) {
            String w = t.getNameOfWork().trim();
            return w.length() > 65 ? w.substring(0, 62) + "..." : w;
        }
        if (t.getNoticeNo() != null && !t.getNoticeNo().isBlank()) {
            return t.getNoticeNo().trim();
        }
        if (t.getPackageNo() != null && !t.getPackageNo().isBlank()) {
            return t.getPackageNo().trim();
        }
        return "Tender #" + t.getTenderId();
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
            incoming.setSubmissionStatus(SUBMISSION_SUBMITTED);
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
        if (!SUBMISSION_SUBMITTED.equalsIgnoreCase(tender.getSubmissionStatus())) {
            throw new IllegalArgumentException(awardRequiresSubmissionMsg);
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
        tender.setSubmissionStatus(SUBMISSION_SUBMITTED);
        if (tender.getSubmittedOn() == null) {
            tender.setSubmittedOn(project.getDateOfSub() != null
                    ? project.getDateOfSub().atStartOfDay()
                    : LocalDateTime.now(ZoneId.systemDefault()));
        }
        tender.setTenderResult(RESULT_PENDING);
        tender.setOurPosition(null);
        tender.setAwardedProjectId(null);
        tender.setSavedProjectId(project.getId());
        NewTender savedTender = newTenderRepository.save(tender);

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

    public void validateAndNormalize(NewTender tender) {
        if (tender.getDepartmentName() == null || tender.getDepartmentName().trim().isEmpty()) {
            throw new IllegalArgumentException(departmentRequiredMsg);
        }
        if (tender.getTenderId() == null || tender.getTenderId().trim().isEmpty()) {
            throw new IllegalArgumentException(tenderIdRequiredMsg);
        }
        tender.setDepartmentName(tender.getDepartmentName().trim());
        tender.setTenderId(tender.getTenderId().trim());

        String subStatus = tender.getSubmissionStatus() != null ? tender.getSubmissionStatus().trim() : SUBMISSION_NOT_SUBMITTED;
        if (SUBMISSION_SUBMITTED.equalsIgnoreCase(subStatus)) {
            if (tender.getSubmittedOn() == null) {
                throw new IllegalArgumentException(submittedOnRequiredMsg);
            }
            tender.setSubmissionStatus(SUBMISSION_SUBMITTED);
            if (tender.getDateOfSub() == null) {
                tender.setDateOfSub(tender.getSubmittedOn().toLocalDate());
            }
        } else {
            tender.setSubmissionStatus(SUBMISSION_NOT_SUBMITTED);
            tender.setSubmittedOn(null);
            String requestedResult = tender.getTenderResult() != null ? tender.getTenderResult().trim() : RESULT_PENDING;
            if (!RESULT_PENDING.equalsIgnoreCase(requestedResult)) {
                throw new IllegalArgumentException(resultRequiresSubmissionMsg);
            }
            tender.setTenderResult(RESULT_PENDING);
            tender.setOurPosition(null);
        }

        String emdStatus = tender.getEmdStatus() != null ? tender.getEmdStatus().trim() : EMD_PENDING;
        if (Boolean.TRUE.equals(tender.getEmdConvertedToSd()) || "Converted into SD".equalsIgnoreCase(emdStatus)) {
            tender.setEmdConvertedToSd(true);
            tender.setEmdStatus("Converted into SD");
            tender.setEmdReleaseDate(null);
        } else if (EMD_NA.equalsIgnoreCase(emdStatus)) {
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
        if (project.getQuotedCost() == null) {
            project.setQuotedCost(tender.getTenderedCost());
        }
        if (project.getQuotedAboveBelowPct() == null) {
            project.setQuotedAboveBelowPct(tender.getAboveBelowPercentage());
        }
        if (project.getFinalContractAmount() == null) {
            project.setFinalContractAmount(tender.getTenderedCost());
        }
        if (project.getFinalAboveBelowPct() == null) {
            project.setFinalAboveBelowPct(tender.getAboveBelowPercentage());
        }
        if (project.getNegotiationDone() == null || project.getNegotiationDone().isBlank()) {
            project.setNegotiationDone("No");
        }
        project.setEmdConvertedToSd(Boolean.TRUE.equals(tender.getEmdConvertedToSd()));
        project.setEmdConversionDate(tender.getEmdConversionDate());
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
        target.setSubmissionStatus(source.getSubmissionStatus());
        target.setLastSubmissionDatetime(source.getLastSubmissionDatetime());
        target.setSubmittedOn(source.getSubmittedOn());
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
