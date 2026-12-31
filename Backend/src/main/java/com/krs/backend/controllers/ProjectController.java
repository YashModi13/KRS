package com.krs.backend.controllers;

import com.krs.backend.dto.ProjectListItemDto;
import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectLocation;
import com.krs.backend.models.ProjectTimeLimit;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.services.DepositService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import jakarta.persistence.EntityManager;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.stream.Collectors;
import jakarta.persistence.criteria.CriteriaQuery;

import com.krs.backend.models.ProjectUploadHistory;
import com.krs.backend.services.ProjectExcelService;
import com.krs.backend.services.SystemErrorLogService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@SuppressWarnings("java:S4684")
@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private static final Logger logger = LoggerFactory.getLogger(ProjectController.class);

    private static final String EXCEL_MEDIA_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String PARAM_ESTIMATED_TENDER_COST = "estimatedTenderCost";
    private static final String PARAM_TENDERED_COST = "tenderedCost";
    private static final String PARAM_TENDER_ID = "tenderId";
    private static final String PARAM_PACKAGE_NO = "packageNo";
    private static final String PARAM_NOTICE_NO = "noticeNo";
    private static final String PARAM_DEPARTMENT_NAME = "departmentName";
    private static final String PARAM_NAME_OF_WORK = "nameOfWork";
    private static final String PARAM_RELATED_TO = "relatedTo";
    private static final String PARAM_REF_PERSON = "refPerson";
    private static final String PARAM_WORK_AWARDED_STATUS = "workAwardedStatus";
    private static final String PARAM_EMD_RETURN_STATUS = "emdReturnStatus";
    private static final String PARAM_STATUS = "status";
    private static final String PARAM_TENDER_AMT_MIN = "tenderAmtMin";
    private static final String PARAM_TENDER_AMT_MAX = "tenderAmtMax";
    private static final String PARAM_AGREEMENT_AMT_MIN = "agreementAmtMin";
    private static final String PARAM_AGREEMENT_AMT_MAX = "agreementAmtMax";
    private static final String PARAM_START_DATE_MIN = "startDateMin";
    private static final String PARAM_START_DATE_MAX = "startDateMax";
    private static final String PARAM_WORK_ORDER_DATE = "workOrderDate";

    private final ProjectRepository projectRepository;
    private final EntityManager entityManager;
    private final ProjectExcelService projectExcelService;
    private final SystemErrorLogService systemErrorLogService;
    private final com.krs.backend.services.DepartmentMasterService departmentMasterService;
    private final com.krs.backend.services.RelatedToMasterService relatedToMasterService;
    private final com.krs.backend.services.RefPersonMasterService refPersonMasterService;
    private final com.krs.backend.services.DepositService depositService;

    @org.springframework.beans.factory.annotation.Value("${app.dashboard.max-time-limit-days:90}")
    private int maxTimeLimitDays;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.department-required:Department Name is required to save the project.}")
    private String departmentRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.tender-id-required:Tender ID is required to save the project.}")
    private String tenderIdRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.tender-id-duplicate:Tender ID '%s' already exists. Tender ID must be unique.}")
    private String tenderIdDuplicateMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.location-block-required:Block / Taluka is required.}")
    private String locationBlockRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.location-school-id-required:School ID is required.}")
    private String locationSchoolIdRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.location-school-name-required:School Name is required.}")
    private String locationSchoolNameRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.location-start-date-before-wo:Site Start Date cannot be earlier than the project Work Order Date (%s).}")
    private String locationStartDateBeforeWoMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.emd-release-date-required:EMD Release Date is required when EMD Status is Released.}")
    private String emdReleaseDateRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.withheld-release-date-required:Withheld Release Date is required when Withheld Status is Released.}")
    private String withheldReleaseDateRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.sd-release-date-required:SD Release Date is required when SD Released is checked.}")
    private String sdReleaseDateRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.rm-first-release-date-required:First RM Release Date is required when First RM status is Received.}")
    private String rmFirstReleaseDateRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.rm-last-release-date-required:Last RM Release Date is required when Last RM status is Received.}")
    private String rmLastReleaseDateRequiredMsg;

    @org.springframework.beans.factory.annotation.Value("${app.messages.validation.location-completion-date-required:Completion Date is required when marking a sub-location as Completed.}")
    private String locationCompletionDateRequiredMsg;

    public ProjectController(ProjectRepository projectRepository,
                             EntityManager entityManager,
                             ProjectExcelService projectExcelService,
                             SystemErrorLogService systemErrorLogService,
                             com.krs.backend.services.DepartmentMasterService departmentMasterService,
                             com.krs.backend.services.RelatedToMasterService relatedToMasterService,
                             com.krs.backend.services.RefPersonMasterService refPersonMasterService,
                             com.krs.backend.services.DepositService depositService) {
        this.projectRepository = projectRepository;
        this.entityManager = entityManager;
        this.projectExcelService = projectExcelService;
        this.systemErrorLogService = systemErrorLogService;
        this.departmentMasterService = departmentMasterService;
        this.relatedToMasterService = relatedToMasterService;
        this.refPersonMasterService = refPersonMasterService;
        this.depositService = depositService;
    }

    /**
     * Upload Projects Excel File with streaming batching and error details logging
     */
    @PostMapping("/upload")
    @PreAuthorize("@rbac.can('PROJECTS', 'UPLOAD')")
    public ResponseEntity<ProjectUploadHistory> uploadProjectsExcel(@RequestParam("file") MultipartFile file, HttpServletRequest request) {
        String username = "system";
        try {
            org.springframework.security.core.Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getName() != null) {
                username = auth.getName();
            }
        } catch (Exception ignored) {
            // Default to "system" if security context is not present or unauthenticated
        }

        try {
            ProjectUploadHistory history = projectExcelService.uploadProjectsExcel(file, username);
            return ResponseEntity.ok(history);
        } catch (IllegalArgumentException e) {
            logger.error("Invalid arguments for Excel upload: {}", e.getMessage(), e);
            systemErrorLogService.logError(e.getClass().getSimpleName(), e.getMessage(), e, request, HttpStatus.BAD_REQUEST.value());
            return ResponseEntity.badRequest().body(ProjectUploadHistory.builder()
                    .filename(file.getOriginalFilename())
                    .uploadedBy(username)
                    .totalRows(0)
                    .successCount(0)
                    .failedCount(0)
                    .status("FAILED")
                    .errorDetails("[\"" + e.getMessage() + "\"]")
                    .build());
        } catch (Exception e) {
            logger.error("Failed to process Excel upload: {}", e.getMessage(), e);
            systemErrorLogService.logError(e.getClass().getSimpleName(), e.getMessage(), e, request, HttpStatus.INTERNAL_SERVER_ERROR.value());
            String detailMsg = e.getMessage() != null ? e.getMessage() : e.toString();
            if (e.getCause() != null && e.getCause().getMessage() != null) {
                detailMsg += " | Cause: " + e.getCause().getMessage();
            }
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ProjectUploadHistory.builder()
                    .filename(file.getOriginalFilename())
                    .uploadedBy(username)
                    .totalRows(0)
                    .successCount(0)
                    .failedCount(0)
                    .status("FAILED")
                    .errorDetails("[\"Failed to process excel file: " + detailMsg.replace("\"", "'") + "\"]")
                    .build());
        }
    }

    /**
     * Get Upload History records
     */
    @GetMapping("/upload-history")
    @PreAuthorize("@rbac.canAny('PROJECTS', 'UPLOAD', 'PROJECTS', 'VIEW')")
    public ResponseEntity<List<ProjectUploadHistory>> getUploadHistory() {
        return ResponseEntity.ok(projectExcelService.getUploadHistory());
    }

    /**
     * Download Excel Report for a specific Bulk Upload execution (ALL, SUCCESS, or FAILED rows)
     */
    @GetMapping("/upload-history/{id}/export")
    @PreAuthorize("@rbac.canAny('PROJECTS', 'EXPORT', 'PROJECTS', 'UPLOAD')")
    public ResponseEntity<StreamingResponseBody> exportUploadHistoryExcel(
            @PathVariable Long id,
            @RequestParam(defaultValue = "ALL") String type,
            HttpServletRequest request) {

        String safeType = "SUCCESS".equalsIgnoreCase(type) ? "SUCCESS"
                : ("FAILED".equalsIgnoreCase(type) ? "FAILED" : "ALL");
        StreamingResponseBody responseBody = outputStream -> {
            try {
                projectExcelService.exportUploadHistoryDataToExcel(id, safeType, outputStream);
            } catch (Exception e) {
                systemErrorLogService.logError(e.getClass().getSimpleName(), "Excel Export Failed: " + e.getMessage(), e, request, HttpStatus.INTERNAL_SERVER_ERROR.value());
                throw new RuntimeException("Failed to export upload history data", e);
            }
        };

        String filename = String.format("Upload_History_%d_%s.xlsx", id, safeType);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType(EXCEL_MEDIA_TYPE))
                .body(responseBody);
    }

    /**
     * Download Excel Template
     */
    @GetMapping("/template")
    @PreAuthorize("@rbac.canAny('PROJECTS', 'UPLOAD', 'PROJECTS', 'VIEW')")
    public ResponseEntity<StreamingResponseBody> downloadTemplate(HttpServletRequest request) {
        StreamingResponseBody responseBody = outputStream -> {
            try {
                projectExcelService.generateTemplate(outputStream);
            } catch (Exception e) {
                systemErrorLogService.logError(e.getClass().getSimpleName(), "Template Download Failed: " + e.getMessage(), e, request, HttpStatus.INTERNAL_SERVER_ERROR.value());
                throw new RuntimeException("Failed to generate template", e);
            }
        };

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"Tender_Details_Template.xlsx\"")
                .contentType(MediaType.parseMediaType(EXCEL_MEDIA_TYPE))
                .body(responseBody);
    }

    /**
     * Stream Export Projects Excel
     */
    @GetMapping("/export/excel")
    @PreAuthorize("@rbac.can('PROJECTS', 'EXPORT')")
    public ResponseEntity<StreamingResponseBody> exportProjectsExcel() {
        StreamingResponseBody responseBody = outputStream -> {
            try {
                projectExcelService.exportProjectsToExcel(outputStream);
            } catch (Exception e) {
                throw new RuntimeException("Failed to export projects", e);
            }
        };

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"Projects_Master_Export.xlsx\"")
                .contentType(MediaType.parseMediaType(EXCEL_MEDIA_TYPE))
                .body(responseBody);
    }

    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> getProjectConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("maxTimeLimitDays", maxTimeLimitDays);
        return ResponseEntity.ok(config);
    }

    @GetMapping("/sub-site-time-limits")
    @Transactional(readOnly = true)
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'PROJECTS', 'VIEW')")
    public ResponseEntity<List<Map<String, Object>>> getSubSiteTimeLimits() {
        List<Project> activeProjects = projectRepository.findByArchivedToNewTenderFalseOrArchivedToNewTenderIsNull();
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.systemDefault());
        List<Map<String, Object>> alerts = new ArrayList<>();

        for (Project p : activeProjects) {
            // List 4 Req 1: When whole project is Completed, remove all its time limit alerts
            if (isProjectCompletedStatus(p.getStatus())) {
                continue;
            }
            java.time.LocalDate latestExt = resolveLatestApprovedExtension(p);
            if (p.getLocations() != null && !p.getLocations().isEmpty()) {
                for (ProjectLocation loc : p.getLocations()) {
                    if (isLocationCompleted(loc)) {
                        continue;
                    }
                    Map<String, Object> item = buildSubSiteTimeLimitAlert(p, loc, latestExt, today);
                    if (item != null) {
                        alerts.add(item);
                    }
                }
            } else {
                Map<String, Object> item = buildProjectLevelTimeLimitAlert(p, latestExt, today);
                if (item != null) {
                    alerts.add(item);
                }
            }
        }

        alerts.sort(java.util.Comparator.comparingLong(m -> ((Number) m.getOrDefault("daysLeft", 99999L)).longValue()));
        return ResponseEntity.ok(alerts);
    }

    private java.time.LocalDate resolveLatestApprovedExtension(Project p) {
        java.time.LocalDate ext = laterDate(p.getCompletionDateExtended(), p.getTimeLimitExtension());
        if (p.getApprovals() != null) {
            for (com.krs.backend.models.Approval a : p.getApprovals()) {
                boolean approved = a.getStatus() == null || a.getStatus().trim().isEmpty()
                        || "Approved".equalsIgnoreCase(a.getStatus().trim());
                if (approved && a.getTimeLimitExtensionDate() != null) {
                    ext = laterDate(ext, a.getTimeLimitExtensionDate());
                }
            }
        }
        return ext;
    }

    private Map<String, Object> buildSubSiteTimeLimitAlert(Project p, ProjectLocation loc,
                                                           java.time.LocalDate latestExt,
                                                           java.time.LocalDate today) {
        java.time.LocalDate baseDate = loc.getClosedDate();
        java.time.LocalDate startDate = loc.getStartDate() != null ? loc.getStartDate() : p.getWorkOrderDate();
        if (baseDate == null && startDate != null && hasLocationTimeLimit(loc)) {
            DurationTotals totals = computeLocationDuration(loc);
            long approxDays = totals.approxDays();
            if (approxDays > 0) {
                baseDate = startDate.plusDays(approxDays);
            }
        }
        boolean isExtended = false;
        java.time.LocalDate effectiveDate = baseDate;
        if (latestExt != null && (effectiveDate == null || latestExt.isAfter(effectiveDate))) {
            effectiveDate = latestExt;
            isExtended = true;
        }
        if (effectiveDate == null) {
            return null;
        }
        long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, effectiveDate);
        if (daysLeft > maxTimeLimitDays) {
            return null;
        }
        return formatTimeLimitAlertRow(p, resolveLocationDisplayLabel(loc), startDate, effectiveDate, daysLeft, isExtended);
    }

    private Map<String, Object> buildProjectLevelTimeLimitAlert(Project p,
                                                                java.time.LocalDate latestExt,
                                                                java.time.LocalDate today) {
        java.time.LocalDate baseDate = p.getCompletionDateActual();
        java.time.LocalDate startDate = p.getWorkOrderDate() != null ? p.getWorkOrderDate() : p.getDateOfSub();
        if (baseDate == null && startDate != null && p.getTimeLimit() != null && !p.getTimeLimit().isBlank()) {
            DurationTotals totals = new DurationTotals();
            parseDurationFromText(totals, p.getTimeLimit());
            long approxDays = totals.approxDays();
            if (approxDays > 0) {
                baseDate = startDate.plusDays(approxDays);
            }
        }
        boolean isExtended = false;
        java.time.LocalDate effectiveDate = baseDate;
        if (latestExt != null && (effectiveDate == null || latestExt.isAfter(effectiveDate))) {
            effectiveDate = latestExt;
            isExtended = true;
        }
        if (effectiveDate == null) {
            return null;
        }
        long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, effectiveDate);
        if (daysLeft > maxTimeLimitDays) {
            return null;
        }
        return formatTimeLimitAlertRow(p, "Overall Project", startDate, effectiveDate, daysLeft, isExtended);
    }

    private Map<String, Object> formatTimeLimitAlertRow(Project p, String subSiteName,
                                                        java.time.LocalDate startDate,
                                                        java.time.LocalDate targetDate,
                                                        long daysLeft,
                                                        boolean isExtended) {
        int progressPct = 50;
        if (startDate != null && targetDate.isAfter(startDate)) {
            long total = java.time.temporal.ChronoUnit.DAYS.between(startDate, targetDate);
            long elapsed = java.time.temporal.ChronoUnit.DAYS.between(startDate, java.time.LocalDate.now(java.time.ZoneId.systemDefault()));
            progressPct = (int) Math.min(100, Math.max(0, Math.round((elapsed * 100.0) / total)));
        } else if (daysLeft < 0) {
            progressPct = 100;
        }

        String projectLabel = "Project #" + p.getId();
        if (p.getPackageNo() != null && !p.getPackageNo().isBlank()) {
            projectLabel = p.getPackageNo().trim();
        } else if (p.getNoticeNo() != null && !p.getNoticeNo().isBlank()) {
            projectLabel = p.getNoticeNo().trim();
        } else if (p.getNameOfWork() != null) {
            projectLabel = p.getNameOfWork();
        }

        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("projectId", p.getId());
        row.put("tenderId", p.getTenderId());
        row.put("projectName", projectLabel);
        row.put("subSiteName", subSiteName);
        row.put("targetDate", targetDate);
        row.put("daysLeft", daysLeft);
        row.put("daysOver", daysLeft < 0 ? Math.abs(daysLeft) : 0L);
        row.put("expired", daysLeft < 0);
        row.put("extended", isExtended);
        row.put("progressPct", progressPct);
        return row;
    }

    private static boolean isLocationCompleted(ProjectLocation loc) {
        if (loc == null) {
            return false;
        }
        if (Boolean.TRUE.equals(loc.getIsCompleted())) {
            return true;
        }
        if (Boolean.FALSE.equals(loc.getIsCompleted())) {
            return false;
        }
        if (loc.getStatus() == null) {
            return false;
        }
        String st = loc.getStatus().trim().toLowerCase(java.util.Locale.ENGLISH);
        return "completed".equals(st) || "work completed".equals(st) || "closed".equals(st);
    }

    private static boolean isProjectCompletedStatus(String status) {
        if (status == null) {
            return false;
        }
        String st = status.trim().toLowerCase(java.util.Locale.ENGLISH);
        return "completed".equals(st) || "work completed".equals(st);
    }

    public static void recalculateProjectStatus(Project project) {
        String current = project.getStatus() != null ? project.getStatus().trim() : "";
        String lower = current.toLowerCase(java.util.Locale.ENGLISH);
        if ("tender not awarded".equals(lower) || "tender documents not submitted".equals(lower)) {
            return;
        }
        if (project.getLocations() != null && !project.getLocations().isEmpty()) {
            int total = project.getLocations().size();
            int completed = 0;
            for (ProjectLocation loc : project.getLocations()) {
                if (isLocationCompleted(loc)) {
                    completed++;
                }
            }
            if (completed == total) {
                project.setStatus("Completed");
                if (project.getWorkAwardedStatus() == null || "Running".equalsIgnoreCase(project.getWorkAwardedStatus())) {
                    project.setWorkAwardedStatus("Work Completed");
                }
            } else {
                project.setStatus("Running");
            }
            return;
        }
        if (project.getCompletionDateActual() != null) {
            project.setStatus("Completed");
            if (project.getWorkAwardedStatus() == null || "Running".equalsIgnoreCase(project.getWorkAwardedStatus())) {
                project.setWorkAwardedStatus("Work Completed");
            }
        } else if (lower.isEmpty() || "completed".equals(lower) || "work completed".equals(lower)) {
            project.setStatus("Running");
        }
    }

    @GetMapping
    @Transactional(readOnly = true)
    @PreAuthorize("@rbac.can('PROJECTS', 'VIEW') or @rbac.can('DASHBOARD', 'VIEW') or @rbac.can('RA_BILLS', 'VIEW') or @rbac.can('APPROVALS', 'VIEW') or @rbac.can('TIME_EXTENSIONS', 'VIEW') or @rbac.can('COMPLETION', 'VIEW')")
    public Map<String, Object> getAllProjects(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam Map<String, String> allParams) {
        
        String sortField = (sortBy != null && SORTABLE_FIELDS.contains(sortBy)) ? sortBy : null;
        boolean ascending = "asc".equalsIgnoreCase(sortDir);

        int safeLimit = Math.min(Math.max(1, limit), 200);
        int safeOffset = Math.max(0, offset);
        // Ordering is applied inside the Specification, so the PageRequest stays unsorted
        PageRequest pageRequest = PageRequest.of(safeOffset / safeLimit, safeLimit, Sort.unsorted());
        
        Specification<Project> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.or(
                cb.isNull(root.get("archivedToNewTender")),
                cb.isFalse(root.get("archivedToNewTender"))
            ));
            addTextPredicates(allParams, root, cb, predicates);
            addStatusPredicates(allParams, root, cb, predicates);
            addNumericAndDatePredicates(allParams, root, cb, predicates);

            if (Long.class != query.getResultType() && long.class != query.getResultType()) {
                if (sortField != null) {
                    applyColumnSort(sortField, ascending, root, query, cb);
                } else {
                    applyDefaultSort(root, query, cb);
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Project> projectPage = projectRepository.findAll(spec, pageRequest);
        long total = projectPage.getTotalElements();
        List<Project> projects = projectPage.getContent();

        Map<String, String> deptMap = buildDepartmentNameMap();
        Map<String, String> relatedToMap = buildRelatedToNameMap();
        Map<String, String> refPersonMap = buildRefPersonNameMap();

        List<ProjectListItemDto> dtos = projects.stream()
                .map(p -> ProjectListItemDto.from(p, deptMap, relatedToMap, refPersonMap))
                .toList();

        Map<String, Object> response = new HashMap<>();
        response.put("data", dtos);
        response.put("total", total);
        return response;
    }

    private Map<String, String> buildDepartmentNameMap() {
        return departmentMasterService.getAllDepartmentMasters().stream()
                .filter(d -> d != null && d.getId() != null && d.getName() != null)
                .collect(Collectors.toMap(d -> d.getId().toString(), d -> d.getName(), (a, b) -> a));
    }

    private Map<String, String> buildRelatedToNameMap() {
        return relatedToMasterService.getAllRelatedToMasters().stream()
                .filter(r -> r != null && r.getId() != null && r.getName() != null)
                .collect(Collectors.toMap(r -> r.getId().toString(), r -> r.getName(), (a, b) -> a));
    }

    private Map<String, String> buildRefPersonNameMap() {
        return refPersonMasterService.getAllRefPersonMasters().stream()
                .filter(r -> r != null && r.getId() != null && r.getName() != null)
                .collect(Collectors.toMap(r -> r.getId().toString(), r -> r.getName(), (a, b) -> a));
    }

    private void resolveMasterDisplayNames(List<Project> projects) {
        if (projects == null || projects.isEmpty()) return;

        Map<String, String> deptMap = buildDepartmentNameMap();
        Map<String, String> relatedToMap = buildRelatedToNameMap();
        Map<String, String> refPersonMap = buildRefPersonNameMap();

        for (Project p : projects) {
            if (p.getDepartmentName() != null && !p.getDepartmentName().trim().isEmpty()) {
                String key = p.getDepartmentName().trim();
                p.setDepartmentName(deptMap.getOrDefault(key, key));
            }
            if (p.getRelatedTo() != null && !p.getRelatedTo().trim().isEmpty()) {
                String key = p.getRelatedTo().trim();
                p.setRelatedTo(relatedToMap.getOrDefault(key, key));
            }
            if (p.getRefPerson() != null && !p.getRefPerson().trim().isEmpty()) {
                String key = p.getRefPerson().trim();
                p.setRefPerson(refPersonMap.getOrDefault(key, key));
            }
        }
    }

    private static final Set<String> TEXT_SORT_FIELDS = Set.of(
        PARAM_TENDER_ID, PARAM_DEPARTMENT_NAME, PARAM_RELATED_TO, PARAM_WORK_AWARDED_STATUS, PARAM_EMD_RETURN_STATUS, PARAM_STATUS
    );
    private static final Set<String> SORTABLE_FIELDS = Set.of(
        PARAM_NOTICE_NO, PARAM_TENDER_ID, PARAM_DEPARTMENT_NAME, PARAM_RELATED_TO, PARAM_ESTIMATED_TENDER_COST, PARAM_TENDERED_COST,
        "aboveBelowPercentage", PARAM_WORK_AWARDED_STATUS, PARAM_WORK_ORDER_DATE, PARAM_EMD_RETURN_STATUS, PARAM_STATUS
    );

    private void applyColumnSort(String field, boolean ascending, Root<Project> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Expression<?> expr;
        if (PARAM_NOTICE_NO.equals(field)) {
            // Column displays noticeNo || packageNo, so sort on the same value
            expr = cb.lower(cb.coalesce(root.<String>get(PARAM_NOTICE_NO), root.<String>get(PARAM_PACKAGE_NO)));
        } else if ("aboveBelowPercentage".equals(field)) {
            // Sort on the query-computed variance (same value shown in UI)
            expr = root.get("variancePct");
        } else if (TEXT_SORT_FIELDS.contains(field)) {
            expr = cb.lower(root.<String>get(field));
        } else {
            expr = root.get(field);
        }
        Expression<Integer> nullsLast = cb.<Integer>selectCase().when(cb.isNull(expr), 1).otherwise(0);
        query.orderBy(
            cb.asc(nullsLast),
            ascending ? cb.asc(expr) : cb.desc(expr),
            ascending ? cb.asc(root.get("id")) : cb.desc(root.get("id"))
        );
    }

    private void applyDefaultSort(Root<Project> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Expression<String> statusLower = cb.lower(cb.coalesce(root.get(PARAM_STATUS), ""));
        Expression<String> awardedLower = cb.lower(cb.coalesce(root.get(PARAM_WORK_AWARDED_STATUS), ""));

        Expression<Integer> isCompleted = cb.<Integer>selectCase()
            .when(cb.or(
                cb.equal(statusLower, "completed"),
                cb.equal(statusLower, "work completed"),
                cb.equal(awardedLower, "work completed")
            ), 1)
            .otherwise(0);

        Expression<?> compDate = cb.coalesce(
            root.get("completionDateActual"),
            root.get(PARAM_WORK_ORDER_DATE)
        );

        query.orderBy(
            cb.asc(isCompleted),
            cb.desc(compDate),
            cb.desc(root.get("id"))
        );
    }

    private void addTextPredicates(Map<String, String> allParams, Root<Project> root, CriteriaBuilder cb, List<Predicate> predicates) {
        if (allParams.containsKey("srNo") && !allParams.get("srNo").trim().isEmpty()) {
            String srVal = allParams.get("srNo").trim();
            try {
                long num = Long.parseLong(srVal);
                predicates.add(cb.equal(root.get("id"), num));
            } catch (NumberFormatException e) {
                predicates.add(cb.like(cb.lower(root.get(PARAM_TENDER_ID)), "%" + srVal.toLowerCase() + "%"));
            }
        }
        if (allParams.containsKey(PARAM_PACKAGE_NO) && !allParams.get(PARAM_PACKAGE_NO).trim().isEmpty()) {
            predicates.add(cb.like(cb.lower(root.get(PARAM_PACKAGE_NO)), "%" + allParams.get(PARAM_PACKAGE_NO).trim().toLowerCase() + "%"));
        }
        if (allParams.containsKey(PARAM_NOTICE_NO) && !allParams.get(PARAM_NOTICE_NO).trim().isEmpty()) {
            String val = "%" + allParams.get(PARAM_NOTICE_NO).trim().toLowerCase() + "%";
            predicates.add(cb.or(
                cb.like(cb.lower(cb.coalesce(root.get(PARAM_NOTICE_NO), "")), val),
                cb.like(cb.lower(cb.coalesce(root.get(PARAM_PACKAGE_NO), "")), val)
            ));
        }
        if (allParams.containsKey(PARAM_TENDER_ID) && !allParams.get(PARAM_TENDER_ID).trim().isEmpty()) {
            predicates.add(cb.like(cb.lower(root.get(PARAM_TENDER_ID)), "%" + allParams.get(PARAM_TENDER_ID).trim().toLowerCase() + "%"));
        }
        if (allParams.containsKey(PARAM_DEPARTMENT_NAME) && !allParams.get(PARAM_DEPARTMENT_NAME).trim().isEmpty()) {
            predicates.add(cb.like(cb.lower(root.get(PARAM_DEPARTMENT_NAME)), "%" + allParams.get(PARAM_DEPARTMENT_NAME).trim().toLowerCase() + "%"));
        }
        if (allParams.containsKey(PARAM_NAME_OF_WORK) && !allParams.get(PARAM_NAME_OF_WORK).trim().isEmpty()) {
            String val = "%" + allParams.get(PARAM_NAME_OF_WORK).trim().toLowerCase() + "%";
            predicates.add(cb.or(
                cb.like(cb.lower(cb.coalesce(root.get(PARAM_NAME_OF_WORK), "")), val),
                cb.like(cb.lower(cb.coalesce(root.get(PARAM_DEPARTMENT_NAME), "")), val)
            ));
        }
    }

    private void addStatusPredicates(Map<String, String> allParams, Root<Project> root, CriteriaBuilder cb, List<Predicate> predicates) {
        if (allParams.containsKey(PARAM_RELATED_TO) && !allParams.get(PARAM_RELATED_TO).trim().isEmpty()) {
            String val = "%" + allParams.get(PARAM_RELATED_TO).trim().toLowerCase() + "%";
            predicates.add(cb.or(
                cb.like(cb.lower(cb.coalesce(root.get(PARAM_RELATED_TO), "")), val),
                cb.like(cb.lower(cb.coalesce(root.get(PARAM_REF_PERSON), "")), val)
            ));
        }
        if (allParams.containsKey(PARAM_REF_PERSON) && !allParams.get(PARAM_REF_PERSON).trim().isEmpty()) {
            predicates.add(cb.like(cb.lower(root.get(PARAM_REF_PERSON)), "%" + allParams.get(PARAM_REF_PERSON).trim().toLowerCase() + "%"));
        }
        if (allParams.containsKey(PARAM_WORK_AWARDED_STATUS) && !allParams.get(PARAM_WORK_AWARDED_STATUS).trim().isEmpty()) {
            String val = "%" + allParams.get(PARAM_WORK_AWARDED_STATUS).trim().toLowerCase() + "%";
            predicates.add(cb.like(cb.lower(cb.coalesce(root.get(PARAM_WORK_AWARDED_STATUS), "")), val));
        }
        if (allParams.containsKey(PARAM_EMD_RETURN_STATUS) && !allParams.get(PARAM_EMD_RETURN_STATUS).trim().isEmpty()) {
            String val = "%" + allParams.get(PARAM_EMD_RETURN_STATUS).trim().toLowerCase() + "%";
            predicates.add(cb.like(cb.lower(cb.coalesce(root.get(PARAM_EMD_RETURN_STATUS), "")), val));
        }
        if (allParams.containsKey(PARAM_STATUS) && !allParams.get(PARAM_STATUS).trim().isEmpty()) {
            String val = "%" + allParams.get(PARAM_STATUS).trim().toLowerCase() + "%";
            predicates.add(cb.like(cb.lower(cb.coalesce(root.get(PARAM_STATUS), "")), val));
        }
    }

    private void addNumericAndDatePredicates(Map<String, String> allParams, Root<Project> root, CriteriaBuilder cb, List<Predicate> predicates) {
        if (allParams.containsKey(PARAM_TENDER_AMT_MIN) && !allParams.get(PARAM_TENDER_AMT_MIN).trim().isEmpty()) {
            predicates.add(cb.greaterThanOrEqualTo(root.get(PARAM_ESTIMATED_TENDER_COST), Double.parseDouble(allParams.get(PARAM_TENDER_AMT_MIN))));
        }
        if (allParams.containsKey(PARAM_TENDER_AMT_MAX) && !allParams.get(PARAM_TENDER_AMT_MAX).trim().isEmpty()) {
            predicates.add(cb.lessThanOrEqualTo(root.get(PARAM_ESTIMATED_TENDER_COST), Double.parseDouble(allParams.get(PARAM_TENDER_AMT_MAX))));
        }
        if (allParams.containsKey(PARAM_AGREEMENT_AMT_MIN) && !allParams.get(PARAM_AGREEMENT_AMT_MIN).trim().isEmpty()) {
            predicates.add(cb.greaterThanOrEqualTo(root.get(PARAM_TENDERED_COST), Double.parseDouble(allParams.get(PARAM_AGREEMENT_AMT_MIN))));
        }
        if (allParams.containsKey(PARAM_AGREEMENT_AMT_MAX) && !allParams.get(PARAM_AGREEMENT_AMT_MAX).trim().isEmpty()) {
            predicates.add(cb.lessThanOrEqualTo(root.get(PARAM_TENDERED_COST), Double.parseDouble(allParams.get(PARAM_AGREEMENT_AMT_MAX))));
        }
        if (allParams.containsKey(PARAM_START_DATE_MIN) && !allParams.get(PARAM_START_DATE_MIN).trim().isEmpty()) {
            predicates.add(cb.greaterThanOrEqualTo(root.get(PARAM_WORK_ORDER_DATE), java.time.LocalDate.parse(allParams.get(PARAM_START_DATE_MIN))));
        }
        if (allParams.containsKey(PARAM_START_DATE_MAX) && !allParams.get(PARAM_START_DATE_MAX).trim().isEmpty()) {
            predicates.add(cb.lessThanOrEqualTo(root.get(PARAM_WORK_ORDER_DATE), java.time.LocalDate.parse(allParams.get(PARAM_START_DATE_MAX))));
        }
    }

    private static final java.time.format.DateTimeFormatter DISPLAY_DATE_FORMAT =
            java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale.ENGLISH);

    private static final java.util.regex.Pattern TOTAL_SECTION_PATTERN =
            java.util.regex.Pattern.compile("Total:\\s*([^|)]+)", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static final java.util.regex.Pattern DURATION_TOKEN_PATTERN =
            java.util.regex.Pattern.compile("(\\d+)\\s*(years?|yrs?|months?|mths?|days?)", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static class DurationTotals {
        int years;
        int months;
        int days;

        long approxDays() {
            return (years * 365L) + (months * 30L) + days;
        }

        boolean isEmpty() {
            return years == 0 && months == 0 && days == 0;
        }

        String format() {
            List<String> parts = new ArrayList<>();
            if (years > 0) {
                parts.add(years + (years == 1 ? " Year" : " Years"));
            }
            if (months > 0) {
                parts.add(months + (months == 1 ? " Month" : " Months"));
            }
            if (days > 0) {
                parts.add(days + (days == 1 ? " Day" : " Days"));
            }
            return parts.isEmpty() ? "" : String.join(", ", parts);
        }
    }

    public static void syncProjectDatesFromLocations(Project project) {
        if (project.getLocations() == null || project.getLocations().isEmpty()) {
            return;
        }

        java.time.LocalDate minStart = null;
        java.time.LocalDate maxClosed = null;
        ProjectLocation maxTimeLimitLoc = null;
        DurationTotals maxTotals = null;
        long maxDays = -1L;
        java.time.LocalDate maxLocClosed = null;

        for (ProjectLocation loc : project.getLocations()) {
            loc.setProject(project);
            minStart = earlierDate(minStart, loc.getStartDate());
            maxClosed = laterDate(maxClosed, loc.getClosedDate());

            if (!hasLocationTimeLimit(loc)) {
                continue;
            }
            DurationTotals locTotals = computeLocationDuration(loc);
            long locDays = locTotals.approxDays();
            if (isLongerTimeline(locDays, loc.getClosedDate(), maxDays, maxLocClosed)) {
                maxDays = locDays;
                maxLocClosed = loc.getClosedDate();
                maxTimeLimitLoc = loc;
                maxTotals = locTotals;
            }
        }

        if (minStart != null) {
            project.setWorkOrderDate(minStart);
        }
        if (maxClosed != null && project.getCompletionDateActual() == null) {
            project.setCompletionDateActual(maxClosed);
        }
        recalculateProjectStatus(project);
        if (maxTimeLimitLoc != null) {
            String summary = buildMaxProjectTimeLimitSummary(maxTimeLimitLoc, maxTotals, maxClosed);
            project.setTimeLimit(summary.length() > 2000 ? summary.substring(0, 1997) + "..." : summary);
        }
    }

    private static java.time.LocalDate earlierDate(java.time.LocalDate current, java.time.LocalDate candidate) {
        if (candidate == null) {
            return current;
        }
        return (current == null || candidate.isBefore(current)) ? candidate : current;
    }

    private static java.time.LocalDate laterDate(java.time.LocalDate current, java.time.LocalDate candidate) {
        if (candidate == null) {
            return current;
        }
        return (current == null || candidate.isAfter(current)) ? candidate : current;
    }

    private static boolean hasLocationTimeLimit(ProjectLocation loc) {
        if (loc.getTimeLimitItems() != null && !loc.getTimeLimitItems().isEmpty()) {
            for (ProjectTimeLimit item : loc.getTimeLimitItems()) {
                boolean hasScope = item.getScope() != null && !item.getScope().trim().isEmpty();
                boolean hasDuration = item.getDuration() != null && item.getDuration() > 0;
                if (hasScope || hasDuration) {
                    return true;
                }
            }
        }
        return loc.getTimeLimit() != null && !loc.getTimeLimit().trim().isEmpty();
    }

    private static boolean isLongerTimeline(long locDays, java.time.LocalDate locClosed,
                                            long currentMaxDays, java.time.LocalDate currentMaxClosed) {
        if (currentMaxDays < 0) {
            return true;
        }
        if (locDays != currentMaxDays) {
            return locDays > currentMaxDays;
        }
        if (locClosed == null) {
            return false;
        }
        return currentMaxClosed == null || locClosed.isAfter(currentMaxClosed);
    }

    private static DurationTotals computeLocationDuration(ProjectLocation loc) {
        DurationTotals totals = new DurationTotals();
        if (loc.getTimeLimitItems() != null && !loc.getTimeLimitItems().isEmpty()) {
            for (ProjectTimeLimit item : loc.getTimeLimitItems()) {
                addDurationToken(totals, item.getDuration(), item.getUnit());
            }
            if (!totals.isEmpty()) {
                return totals;
            }
        }
        parseDurationFromText(totals, loc.getTimeLimit());
        return totals;
    }

    private static void parseDurationFromText(DurationTotals totals, String text) {
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        java.util.regex.Matcher totalMatcher = TOTAL_SECTION_PATTERN.matcher(text);
        String source = totalMatcher.find()
                ? totalMatcher.group(1)
                : text.replaceAll("\\(.*\\)", "");
        java.util.regex.Matcher tokenMatcher = DURATION_TOKEN_PATTERN.matcher(source);
        while (tokenMatcher.find()) {
            int val = Integer.parseInt(tokenMatcher.group(1));
            addDurationToken(totals, val, tokenMatcher.group(2));
        }
    }

    private static void addDurationToken(DurationTotals totals, Integer value, String unitRaw) {
        if (value == null || value <= 0) {
            return;
        }
        String unit = unitRaw != null ? unitRaw.trim().toLowerCase(java.util.Locale.ENGLISH) : "months";
        if (unit.startsWith("year") || unit.startsWith("yr")) {
            totals.years += value;
        } else if (unit.startsWith("day")) {
            totals.days += value;
        } else {
            totals.months += value;
        }
    }

    private static String buildMaxProjectTimeLimitSummary(ProjectLocation maxLoc, DurationTotals maxTotals,
                                                          java.time.LocalDate maxClosed) {
        String label = resolveLocationDisplayLabel(maxLoc);
        String durationStr = (maxTotals != null && !maxTotals.isEmpty())
                ? maxTotals.format()
                : (maxLoc.getTimeLimit() != null ? maxLoc.getTimeLimit().trim() : "");
        if (maxClosed != null) {
            return durationStr + " (" + label + " | Target Close: " + maxClosed.format(DISPLAY_DATE_FORMAT) + ")";
        }
        return durationStr + " (" + label + ")";
    }

    private static String resolveLocationDisplayLabel(ProjectLocation loc) {
        if (loc.getSchoolName() != null && !loc.getSchoolName().trim().isEmpty()) {
            return loc.getSchoolName().trim();
        }
        if (loc.getVillageName() != null && !loc.getVillageName().trim().isEmpty()) {
            return loc.getVillageName().trim();
        }
        if (loc.getBlock() != null && !loc.getBlock().trim().isEmpty()) {
            return loc.getBlock().trim();
        }
        return "Sub-Site";
    }

    @GetMapping("/check-tender-id")
    @PreAuthorize("@rbac.canAny('PROJECTS', 'CREATE', 'PROJECTS', 'EDIT')")
    public ResponseEntity<Map<String, Boolean>> checkTenderIdExists(
            @RequestParam String tenderId,
            @RequestParam(required = false) Long excludeId) {
        boolean exists;
        if (tenderId == null || tenderId.trim().isEmpty()) {
            exists = false;
        } else if (excludeId != null && excludeId > 0) {
            exists = projectRepository.existsByTenderIdAndIdNot(tenderId.trim(), excludeId);
        } else {
            exists = projectRepository.existsByTenderId(tenderId.trim());
        }
        return ResponseEntity.ok(Collections.singletonMap("exists", exists));
    }

    private ResponseEntity<Object> validateProjectHeader(Project project) {
        if (project.getDepartmentName() == null || project.getDepartmentName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "DepartmentNameRequired",
                "message", departmentRequiredMsg
            ));
        }
        if (project.getTenderId() == null || project.getTenderId().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "TenderIdRequired",
                "message", tenderIdRequiredMsg
            ));
        }
        if (Boolean.TRUE.equals(project.getEmdConvertedToSd())) {
            String err = com.krs.backend.services.ProjectFinancialHelper.validateAndApplyEmdConversion(project);
            if (err != null) {
                return ResponseEntity.badRequest().body(Map.of("error", "EmdConversionError", "message", err));
            }
        } else {
            String emdStatus = project.getEmdStatus() != null ? project.getEmdStatus().trim() : "Pending";
            if ("NA".equalsIgnoreCase(emdStatus)) {
                project.setEmdStatus("NA");
                project.setEmdValidityDate(null);
                project.setEmdReleaseDate(null);
            } else if ("Released".equalsIgnoreCase(emdStatus)) {
                if (project.getEmdReleaseDate() == null) {
                    return ResponseEntity.badRequest().body(Map.of(
                        "error", "EmdReleaseDateRequired",
                        "message", emdReleaseDateRequiredMsg
                    ));
                }
                project.setEmdStatus("Released");
                project.setEmdReturnStatus("Released");
            } else if ("Converted into SD".equalsIgnoreCase(emdStatus)) {
                String restored = (project.getEmdPreviousStatus() != null && !project.getEmdPreviousStatus().isBlank())
                        ? project.getEmdPreviousStatus()
                        : "Pending";
                project.setEmdStatus(restored);
                project.setEmdReturnStatus(restored);
                project.setEmdConversionDate(null);
                project.setEmdPreviousStatus(null);
            } else {
                project.setEmdStatus("Pending");
                project.setEmdReleaseDate(null);
            }
        }
        String withheldStatus = project.getWithheldStatus() != null ? project.getWithheldStatus().trim() : "Not Released";
        if ("Released".equalsIgnoreCase(withheldStatus)) {
            if (project.getWithheldReleaseDate() == null) {
                return ResponseEntity.badRequest().body(Map.of(
                    "error", "WithheldReleaseDateRequired",
                    "message", withheldReleaseDateRequiredMsg
                ));
            }
            project.setWithheldStatus("Released");
        } else {
            project.setWithheldStatus("Not Released");
            project.setWithheldReleaseDate(null);
        }
        if (Boolean.TRUE.equals(project.getSdReleased())) {
            if (project.getSdReleaseDate() == null) {
                return ResponseEntity.badRequest().body(Map.of(
                    "error", "SdReleaseDateRequired",
                    "message", sdReleaseDateRequiredMsg
                ));
            }
            project.setSdReturnStatus("Released");
        } else {
            project.setSdReleased(false);
            project.setSdReleaseDate(null);
            if ("Released".equalsIgnoreCase(project.getSdReturnStatus())) {
                project.setSdReturnStatus("Pending");
            }
        }
        if ("Received".equalsIgnoreCase(project.getRmFirstStatus())) {
            if (project.getRmFirstReleaseDate() == null) {
                return ResponseEntity.badRequest().body(Map.of(
                    "error", "RmFirstReleaseDateRequired",
                    "message", rmFirstReleaseDateRequiredMsg
                ));
            }
        } else {
            project.setRmFirstReleaseDate(null);
        }
        if ("Received".equalsIgnoreCase(project.getRmLastStatus())) {
            if (project.getRmLastReleaseDate() == null) {
                return ResponseEntity.badRequest().body(Map.of(
                    "error", "RmLastReleaseDateRequired",
                    "message", rmLastReleaseDateRequiredMsg
                ));
            }
        } else {
            project.setRmLastReleaseDate(null);
        }
        if (project.getId() == null) {
            if (project.getWorkOrderDate() == null) {
                return ResponseEntity.badRequest().body(Map.of(
                    "error", "WorkOrderDateRequired",
                    "message", "Work Order Date is required."
                ));
            }
            if (project.getSitePossessionDate() == null) {
                return ResponseEntity.badRequest().body(Map.of(
                    "error", "SitePossessionDateRequired",
                    "message", "Site Possession Date is required."
                ));
            }
        }
        String dlpBasis = project.getDlpCalculatedFrom() != null
                ? project.getDlpCalculatedFrom().trim().toUpperCase(java.util.Locale.ENGLISH)
                : "WORK_COMPLETION";
        if ("WORK_ORDER".equals(dlpBasis) && project.getWorkOrderDate() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "WorkOrderDateRequired",
                "message", "Work Order Date is required when DLP is calculated from Work Order Date."
            ));
        }
        if ("SITE_POSSESSION".equals(dlpBasis) && project.getSitePossessionDate() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "SitePossessionDateRequired",
                "message", "Site Possession Date is required when DLP is calculated from Site Possession Date."
            ));
        }
        return null;
    }

    @Transactional
    @PostMapping
    @PreAuthorize("@rbac.can('PROJECTS', 'CREATE')")
    public ResponseEntity<Object> createProject(@RequestBody Project project) {
        ResponseEntity<Object> validationError = validateProjectHeader(project);
        if (validationError != null) {
            return validationError;
        }
        String trimmedTenderId = project.getTenderId().trim();
        project.setTenderId(trimmedTenderId);
        project.setDepartmentName(project.getDepartmentName().trim());
        if (projectRepository.existsByTenderId(trimmedTenderId)) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "DuplicateTenderId",
                "message", String.format(tenderIdDuplicateMsg, trimmedTenderId)
            ));
        }
        syncProjectDatesFromLocations(project);
        linkNewProjectLocations(project);
        String list6Err = com.krs.backend.services.ProjectFinancialHelper.validateAndApplyList6(
                project, project.getNegotiationRounds() != null ? new ArrayList<>(project.getNegotiationRounds()) : null
        );
        if (list6Err != null) {
            return ResponseEntity.badRequest().body(Map.of("error", "ValidationError", "message", list6Err));
        }
        syncDlpFields(project, true);
        recalculateProjectStatus(project);
        if (project.getTimeLimitItems() != null) {
            int order = 1;
            for (ProjectTimeLimit item : project.getTimeLimitItems()) {
                item.setProject(project);
                item.setLocation(null);
                if (item.getSortOrder() == null) {
                    item.setSortOrder(order);
                }
                order++;
            }
        }
        Project savedProject = projectRepository.save(project);
        depositService.syncFromProject(savedProject);
        initializeProjectAssociations(savedProject);
        return ResponseEntity.ok(savedProject);
    }

    private void syncDlpFields(Project project, boolean allowLegacyFallback) {
        if (allowLegacyFallback && (project.getLiabilityPeriodMonths() == null || project.getLiabilityPeriodMonths() <= 0)) {
            Integer effective = project.getEffectiveDlpMonths();
            if (effective != null && effective > 0) {
                project.setLiabilityPeriodMonths(effective);
            }
        }
        com.krs.backend.services.ProjectFinancialHelper.applyDlpCalculation(project);
        if (project.getLiabilityPeriodMonths() == null || project.getLiabilityPeriodMonths() <= 0) {
            project.setLiabilityPeriodMonths(null);
            project.setLiabilityPeriodYears(null);
            project.setDefectsLiabilityPeriod(null);
            project.setDlpEndedOn(null);
        }
    }

    private void initializeProjectAssociations(Project project) {
        if (project.getLocations() != null) {
            org.hibernate.Hibernate.initialize(project.getLocations());
            for (ProjectLocation loc : project.getLocations()) {
                if (loc.getTimeLimitItems() != null) {
                    org.hibernate.Hibernate.initialize(loc.getTimeLimitItems());
                }
            }
        }
        if (project.getRaBills() != null) {
            org.hibernate.Hibernate.initialize(project.getRaBills());
        }
        if (project.getApprovals() != null) {
            org.hibernate.Hibernate.initialize(project.getApprovals());
        }
        if (project.getTimeLimitItems() != null) {
            org.hibernate.Hibernate.initialize(project.getTimeLimitItems());
        }
        if (project.getNegotiationRounds() != null) {
            org.hibernate.Hibernate.initialize(project.getNegotiationRounds());
        }
    }

    @Transactional(readOnly = true)
    @GetMapping("/{id}")
    @PreAuthorize("@rbac.can('PROJECTS', 'VIEW') or @rbac.can('DASHBOARD', 'VIEW') or @rbac.can('RA_BILLS', 'VIEW') or @rbac.can('APPROVALS', 'VIEW') or @rbac.can('TIME_EXTENSIONS', 'VIEW') or @rbac.can('COMPLETION', 'VIEW')")
    public ResponseEntity<Project> getProjectById(@PathVariable Long id) {
        return projectRepository.findById(id).map(project -> {
            // Touch lazy-loaded collections to initialize them within the transaction
            initializeProjectAssociations(project);
            resolveMasterDisplayNames(Collections.singletonList(project));
            return ResponseEntity.ok(project);
        }).orElse(ResponseEntity.notFound().build());
    }

    @Transactional
    @PutMapping("/{id}")
    @PreAuthorize("@rbac.can('PROJECTS', 'EDIT')")
    public ResponseEntity<Object> updateProject(@PathVariable Long id, @RequestBody Project projectDetails) {
        ResponseEntity<Object> validationError = validateProjectHeader(projectDetails);
        if (validationError != null) {
            return validationError;
        }
        String trimmedTenderId = projectDetails.getTenderId().trim();
        projectDetails.setTenderId(trimmedTenderId);
        projectDetails.setDepartmentName(projectDetails.getDepartmentName().trim());
        if (projectRepository.existsByTenderIdAndIdNot(trimmedTenderId, id)) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "DuplicateTenderId",
                "message", String.format(tenderIdDuplicateMsg, trimmedTenderId)
            ));
        }
        return projectRepository.findById(id).map(project -> {
            project.setWorkOrderNumber(projectDetails.getWorkOrderNumber());
            project.setDepartmentName(projectDetails.getDepartmentName());
            project.setDateOfSub(projectDetails.getDateOfSub());
            project.setPackageNo(projectDetails.getPackageNo());
            project.setNoticeNo(projectDetails.getNoticeNo());
            project.setTenderId(projectDetails.getTenderId());
            project.setNameOfWork(projectDetails.getNameOfWork());
            project.setRelatedTo(projectDetails.getRelatedTo());
            project.setTenderFee(projectDetails.getTenderFee());
            project.setTenderFeeNo(projectDetails.getTenderFeeNo());
            project.setTfDdInFavourOf(projectDetails.getTfDdInFavourOf());
            project.setDdNo(projectDetails.getDdNo());
            project.setEmdAmt(projectDetails.getEmdAmt());
            project.setEmdNo(projectDetails.getEmdNo());
            project.setEmdDdInFavourOf(projectDetails.getEmdDdInFavourOf());
            project.setEmdStatus(projectDetails.getEmdStatus());
            project.setEmdValidityDate(projectDetails.getEmdValidityDate());
            project.setEmdReleaseDate(projectDetails.getEmdReleaseDate());
            project.setLiabilityPeriodMonths(projectDetails.getLiabilityPeriodMonths());
            project.setWithheldStatus(projectDetails.getWithheldStatus());
            project.setWithheldReleaseDate(projectDetails.getWithheldReleaseDate());
            project.setEstimatedTenderCost(projectDetails.getEstimatedTenderCost());
            project.setTenderedCost(projectDetails.getTenderedCost());
            project.setAboveBelowPercentage(projectDetails.getAboveBelowPercentage());
            project.setRefPerson(projectDetails.getRefPerson());
            project.setWorkAwardedStatus(projectDetails.getWorkAwardedStatus());
            project.setWorkOrderDate(projectDetails.getWorkOrderDate());
            project.setTimeLimit(projectDetails.getTimeLimit());
            project.setSecurityDepositAmount(projectDetails.getSecurityDepositAmount());
            project.setSdFdrNo(projectDetails.getSdFdrNo());
            project.setSecurityDepositDate(projectDetails.getSecurityDepositDate());
            project.setSdMode(projectDetails.getSdMode());
            project.setSdRefNo(projectDetails.getSdRefNo());
            project.setSdBankName(projectDetails.getSdBankName());
            project.setSdStatus(projectDetails.getSdStatus());
            project.setSdBgType(projectDetails.getSdBgType());
            project.setSdBgAmount(projectDetails.getSdBgAmount());
            project.setSdBgDate(projectDetails.getSdBgDate());
            project.setSdMmPercent(projectDetails.getSdMmPercent());
            project.setSdMmFdrAmount(projectDetails.getSdMmFdrAmount());
            project.setSdMmFdrNo(projectDetails.getSdMmFdrNo());
            project.setSdMmFdrDate(projectDetails.getSdMmFdrDate());
            project.setEmdConvertedToSd(projectDetails.getEmdConvertedToSd());
            project.setEmdConversionDate(projectDetails.getEmdConversionDate());
            project.setSdBalanceAmount(projectDetails.getSdBalanceAmount());
            project.setSdBalanceType(projectDetails.getSdBalanceType());
            project.setSdBalanceRefNo(projectDetails.getSdBalanceRefNo());
            project.setSdBalanceBankName(projectDetails.getSdBalanceBankName());
            project.setSdBalanceDate(projectDetails.getSdBalanceDate());
            project.setSitePossessionDate(projectDetails.getSitePossessionDate());
            project.setDlpCalculatedFrom(projectDetails.getDlpCalculatedFrom());
            project.setNegotiationDone(projectDetails.getNegotiationDone());
            project.setNegotiationDate(projectDetails.getNegotiationDate());
            project.setNegotiationLetterNo(projectDetails.getNegotiationLetterNo());
            project.setNegotiatedAmount(projectDetails.getNegotiatedAmount());
            project.setNegotiatedAboveBelowPct(projectDetails.getNegotiatedAboveBelowPct());
            if (project.getQuotedCost() == null) {
                project.setQuotedCost(projectDetails.getQuotedCost() != null ? projectDetails.getQuotedCost() : project.getTenderedCost());
            }
            if (project.getQuotedAboveBelowPct() == null) {
                project.setQuotedAboveBelowPct(projectDetails.getQuotedAboveBelowPct() != null ? projectDetails.getQuotedAboveBelowPct() : project.getAboveBelowPercentage());
            }
            project.setRemarks(projectDetails.getRemarks());
            project.setSdRabDeduction(projectDetails.getSdRabDeduction());
            project.setSdRabReturnAmount(projectDetails.getSdRabReturnAmount());
            project.setAdditionalDeduction(projectDetails.getAdditionalDeduction());
            project.setWorkCompletedAmount(projectDetails.getWorkCompletedAmount());
            project.setPendingWorkAmount(projectDetails.getPendingWorkAmount());
            project.setCompletionDateActual(projectDetails.getCompletionDateActual());
            syncDlpFields(project, false);
            project.setEmdReturnStatus(projectDetails.getEmdReturnStatus());
            project.setSdReturnStatus(projectDetails.getSdReturnStatus());
            project.setSdRmRabReturnStatus(projectDetails.getSdRmRabReturnStatus());
            project.setSdReleased(projectDetails.getSdReleased());
            project.setSdReleaseDate(projectDetails.getSdReleaseDate());
            project.setRmFirstPercent(projectDetails.getRmFirstPercent());
            project.setRmFirstReleaseCondition(projectDetails.getRmFirstReleaseCondition());
            project.setRmFirstDueDate(projectDetails.getRmFirstDueDate());
            project.setRmFirstAmount(projectDetails.getRmFirstAmount());
            project.setRmFirstStatus(projectDetails.getRmFirstStatus());
            project.setRmFirstReleaseDate(projectDetails.getRmFirstReleaseDate());
            project.setRmLastPercent(projectDetails.getRmLastPercent());
            project.setRmLastReleaseCondition(projectDetails.getRmLastReleaseCondition());
            project.setRmLastDueDate(projectDetails.getRmLastDueDate());
            project.setRmLastAmount(projectDetails.getRmLastAmount());
            project.setRmLastStatus(projectDetails.getRmLastStatus());
            project.setRmLastReleaseDate(projectDetails.getRmLastReleaseDate());
            project.setStatus(projectDetails.getStatus());
            project.setRetentionMoneyPerBill(projectDetails.getRetentionMoneyPerBill());
            project.setExtraExcessAmount(projectDetails.getExtraExcessAmount());
            project.setTimeLimitExtension(projectDetails.getTimeLimitExtension());
            
            updateProjectChildCollections(project, projectDetails);
            syncProjectDatesFromLocations(project);
            String list6Err = com.krs.backend.services.ProjectFinancialHelper.validateAndApplyList6(
                    project,
                    projectDetails.getNegotiationRounds() != null ? new ArrayList<>(projectDetails.getNegotiationRounds()) : null
            );
            if (list6Err != null) {
                return ResponseEntity.badRequest().body((Object) Map.of("error", "ValidationError", "message", list6Err));
            }
            syncDlpFields(project, false);
            recalculateProjectStatus(project);
            Project updated = projectRepository.save(project);
            depositService.syncFromProject(updated);
            initializeProjectAssociations(updated);
            return ResponseEntity.ok((Object) updated);
        }).orElse(ResponseEntity.notFound().build());
    }

    private static void linkNewProjectLocations(Project project) {
        if (project.getLocations() == null) {
            return;
        }
        for (ProjectLocation loc : project.getLocations()) {
            loc.setProject(project);
            loc.setTenderId(project.getTenderId());
            List<ProjectTimeLimit> incoming = loc.getTimeLimitItems() != null
                    ? new ArrayList<>(loc.getTimeLimitItems())
                    : Collections.emptyList();
            syncLocationTimeLimits(project, loc, incoming);
        }
    }

    private static void syncLocationTimeLimits(Project project, ProjectLocation target, List<ProjectTimeLimit> incomingItems) {
        if (incomingItems == null) {
            return;
        }
        if (target.getTimeLimitItems() == null) {
            target.setTimeLimitItems(new ArrayList<>());
        } else {
            target.getTimeLimitItems().clear();
        }
        int order = 1;
        for (ProjectTimeLimit incoming : incomingItems) {
            ProjectTimeLimit item = ProjectTimeLimit.builder()
                    .project(project)
                    .location(target)
                    .scope(incoming.getScope())
                    .duration(incoming.getDuration())
                    .unit(incoming.getUnit())
                    .sortOrder(incoming.getSortOrder() != null ? incoming.getSortOrder() : order)
                    .build();
            target.getTimeLimitItems().add(item);
            order++;
        }
    }

    private static void copyLocationFields(Project project, ProjectLocation target, ProjectLocation source) {
        target.setProject(project);
        target.setTenderId(project.getTenderId());
        target.setVillageName(source.getVillageName());
        target.setTaluka(source.getTaluka());
        target.setDistrict(source.getDistrict());
        target.setBlock(source.getBlock());
        target.setSchoolId(source.getSchoolId());
        target.setSchoolName(source.getSchoolName());
        target.setHead(source.getHead());
        target.setRepairing(source.getRepairing());
        target.setNewAcr(source.getNewAcr());
        target.setNewMdmSqm(source.getNewMdmSqm());
        target.setNewCwRmt(source.getNewCwRmt());
        target.setGtb(source.getGtb());
        target.setBtb(source.getBtb());
        target.setCwsnToilet(source.getCwsnToilet());
        target.setShed(source.getShed());
        target.setStatus(source.getStatus());
        target.setPhysicalProgress(source.getPhysicalProgress());
        target.setFinancialProgress(source.getFinancialProgress());
        target.setTimeLimit(source.getTimeLimit());
        target.setStartDate(source.getStartDate());
        target.setClosedDate(source.getClosedDate());

        // List 4 Req 1: sync Completed checkbox, Completion Date, and Status
        if (Boolean.TRUE.equals(source.getIsCompleted())) {
            target.setIsCompleted(true);
            target.setStatus("Completed");
            target.setActualCompletionDate(source.getActualCompletionDate() != null
                    ? source.getActualCompletionDate()
                    : java.time.LocalDate.now(java.time.ZoneId.systemDefault()));
        } else if (Boolean.FALSE.equals(source.getIsCompleted())) {
            target.setIsCompleted(false);
            target.setActualCompletionDate(null);
            String st = source.getStatus() != null ? source.getStatus().trim().toLowerCase(java.util.Locale.ENGLISH) : "";
            if ("completed".equals(st) || "work completed".equals(st) || "closed".equals(st)) {
                target.setStatus("Running");
            }
        } else {
            boolean statusSaysDone = source.getStatus() != null && List.of("completed", "work completed", "closed")
                    .contains(source.getStatus().trim().toLowerCase(java.util.Locale.ENGLISH));
            target.setIsCompleted(statusSaysDone);
            target.setActualCompletionDate(statusSaysDone ? source.getActualCompletionDate() : null);
        }
    }

    private static void mergeProjectLocations(Project project, List<ProjectLocation> incomingLocations) {
        if (project.getLocations() == null) {
            project.setLocations(new ArrayList<>());
        }
        Map<Long, ProjectLocation> existingById = new HashMap<>();
        for (ProjectLocation existing : project.getLocations()) {
            if (existing.getId() != null) {
                existingById.put(existing.getId(), existing);
            }
        }

        List<ProjectLocation> merged = new ArrayList<>();
        for (ProjectLocation incoming : incomingLocations) {
            List<ProjectTimeLimit> incomingTimeLimits = incoming.getTimeLimitItems() != null
                    ? new ArrayList<>(incoming.getTimeLimitItems())
                    : null;
            if (incoming.getId() != null && existingById.containsKey(incoming.getId())) {
                ProjectLocation target = existingById.get(incoming.getId());
                copyLocationFields(project, target, incoming);
                syncLocationTimeLimits(project, target, incomingTimeLimits);
                merged.add(target);
            } else {
                incoming.setId(null);
                copyLocationFields(project, incoming, incoming);
                incoming.setTimeLimitItems(new ArrayList<>());
                syncLocationTimeLimits(project, incoming, incomingTimeLimits);
                merged.add(incoming);
            }
        }

        project.getLocations().clear();
        project.getLocations().addAll(merged);
    }

    private static void syncProjectTimeLimitItems(Project project, List<ProjectTimeLimit> incomingItems) {
        if (project.getTimeLimitItems() == null) {
            project.setTimeLimitItems(new ArrayList<>());
        } else {
            project.getTimeLimitItems().clear();
        }
        int order = 1;
        for (ProjectTimeLimit incoming : incomingItems) {
            ProjectTimeLimit item = ProjectTimeLimit.builder()
                    .project(project)
                    .location(null)
                    .scope(incoming.getScope())
                    .duration(incoming.getDuration())
                    .unit(incoming.getUnit())
                    .sortOrder(incoming.getSortOrder() != null ? incoming.getSortOrder() : order)
                    .build();
            project.getTimeLimitItems().add(item);
            order++;
        }
    }

    private static void updateProjectChildCollections(Project project, Project projectDetails) {
        if (projectDetails.getLocations() != null) {
            mergeProjectLocations(project, projectDetails.getLocations());
        }

        if (projectDetails.getTimeLimitItems() != null) {
            syncProjectTimeLimitItems(project, projectDetails.getTimeLimitItems());
        }
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@rbac.can('PROJECTS', 'DELETE')")
    public ResponseEntity<Void> deleteProject(@PathVariable Long id) {
        return projectRepository.findById(id).map(project -> {
            projectRepository.delete(project);
            return ResponseEntity.ok().<Void>build();
        }).orElse(ResponseEntity.notFound().build());
    }

    private ResponseEntity<Object> validateLocationFields(ProjectLocation location) {
        if (location.getBlock() == null || location.getBlock().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "LocationBlockRequired",
                "message", locationBlockRequiredMsg
            ));
        }
        if (location.getSchoolId() == null || location.getSchoolId().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "LocationSchoolIdRequired",
                "message", locationSchoolIdRequiredMsg
            ));
        }
        if (location.getSchoolName() == null || location.getSchoolName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "LocationSchoolNameRequired",
                "message", locationSchoolNameRequiredMsg
            ));
        }
        location.setBlock(location.getBlock().trim());
        location.setSchoolId(location.getSchoolId().trim());
        location.setSchoolName(location.getSchoolName().trim());
        return null;
    }

    private ResponseEntity<Object> validateLocationStartDate(ProjectLocation location, java.time.LocalDate workOrderDate) {
        if (location.getStartDate() != null && workOrderDate != null && location.getStartDate().isBefore(workOrderDate)) {
            String formattedDate = workOrderDate.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy"));
            return ResponseEntity.badRequest().body(Map.of(
                "error", "LocationStartDateBeforeWorkOrder",
                "message", String.format(locationStartDateBeforeWoMsg, formattedDate)
            ));
        }
        return null;
    }

    @Transactional
    @PostMapping("/{id}/locations")
    @PreAuthorize("@rbac.can('PROJECTS', 'EDIT')")
    public ResponseEntity<Object> addLocation(@PathVariable Long id, @RequestBody ProjectLocation location) {
        ResponseEntity<Object> validationError = validateLocationFields(location);
        if (validationError != null) {
            return validationError;
        }
        return projectRepository.findById(id).map(project -> {
            ResponseEntity<Object> dateError = validateLocationStartDate(location, project.getWorkOrderDate());
            if (dateError != null) {
                return dateError;
            }
            List<ProjectTimeLimit> incomingTimeLimits = location.getTimeLimitItems() != null
                    ? new ArrayList<>(location.getTimeLimitItems())
                    : null;
            location.setId(null);
            location.setProject(project);
            location.setTenderId(project.getTenderId());
            location.setTimeLimitItems(new ArrayList<>());
            syncLocationTimeLimits(project, location, incomingTimeLimits);
            if (project.getLocations() == null) {
                project.setLocations(new ArrayList<>());
            }
            project.getLocations().add(location);
            syncProjectDatesFromLocations(project);
            projectRepository.save(project);
            return ResponseEntity.ok((Object) location);
        }).orElse(ResponseEntity.notFound().build());
    }

    @Transactional
    @PutMapping("/{id}/locations/{locationId}")
    @PreAuthorize("@rbac.can('PROJECTS', 'EDIT')")
    public ResponseEntity<Object> updateLocation(
            @PathVariable Long id, 
            @PathVariable Long locationId, 
            @RequestBody ProjectLocation locationDetails) {
        ResponseEntity<Object> validationError = validateLocationFields(locationDetails);
        if (validationError != null) {
            return validationError;
        }
        return projectRepository.findById(id).map(project -> {
            ResponseEntity<Object> dateError = validateLocationStartDate(locationDetails, project.getWorkOrderDate());
            if (dateError != null) {
                return dateError;
            }
            ProjectLocation target = null;
            if (project.getLocations() != null) {
                for (ProjectLocation loc : project.getLocations()) {
                    if (loc.getId() != null && loc.getId().equals(locationId)) {
                        target = loc;
                        break;
                    }
                }
            }
            if (target != null) {
                copyLocationFields(project, target, locationDetails);
                syncLocationTimeLimits(project, target, locationDetails.getTimeLimitItems());

                syncProjectDatesFromLocations(project);
                projectRepository.save(project);
                return ResponseEntity.ok((Object) target);
            }
            return ResponseEntity.notFound().build();
        }).orElse(ResponseEntity.notFound().build());
    }

    @Transactional
    @PatchMapping("/{id}/locations/{locationId}/completion")
    @PreAuthorize("@rbac.can('PROJECTS', 'EDIT')")
    public ResponseEntity<Object> toggleLocationCompletion(
            @PathVariable Long id,
            @PathVariable Long locationId,
            @RequestBody Map<String, Object> payload) {
        return projectRepository.findById(id).map(project -> {
            ProjectLocation target = null;
            if (project.getLocations() != null) {
                for (ProjectLocation loc : project.getLocations()) {
                    if (loc.getId() != null && loc.getId().equals(locationId)) {
                        target = loc;
                        break;
                    }
                }
            }
            if (target == null) {
                return ResponseEntity.notFound().build();
            }
            boolean completed = Boolean.TRUE.equals(payload.get("isCompleted"))
                    || "true".equalsIgnoreCase(String.valueOf(payload.get("isCompleted")));
            java.time.LocalDate completionDate = null;
            Object rawDate = payload.get("actualCompletionDate");
            if (rawDate != null) {
                String ds = String.valueOf(rawDate).trim();
                if (!ds.isEmpty() && !"null".equalsIgnoreCase(ds)) {
                    completionDate = java.time.LocalDate.parse(ds.substring(0, Math.min(10, ds.length())));
                }
            }
            if (completed) {
                target.setIsCompleted(true);
                target.setStatus("Completed");
                target.setActualCompletionDate(completionDate != null
                        ? completionDate
                        : java.time.LocalDate.now(java.time.ZoneId.systemDefault()));
            } else {
                target.setIsCompleted(false);
                target.setStatus("Running");
                target.setActualCompletionDate(null);
            }
            syncProjectDatesFromLocations(project);
            recalculateProjectStatus(project);
            projectRepository.save(project);

            Map<String, Object> result = new java.util.LinkedHashMap<>();
            result.put("location", target);
            result.put("projectStatus", project.getStatus());
            return ResponseEntity.ok((Object) result);
        }).orElse(ResponseEntity.notFound().build());
    }

    @Transactional
    @DeleteMapping("/{id}/locations/{locationId}")
    @PreAuthorize("@rbac.can('PROJECTS', 'EDIT')")
    public ResponseEntity<Void> deleteLocation(@PathVariable Long id, @PathVariable Long locationId) {
        return projectRepository.findById(id).map(project -> {
            if (project.getLocations() != null) {
                project.getLocations().removeIf(loc -> loc.getId() != null && loc.getId().equals(locationId));
            }
            syncProjectDatesFromLocations(project);
            recalculateProjectStatus(project);
            projectRepository.save(project);
            return ResponseEntity.ok().<Void>build();
        }).orElse(ResponseEntity.notFound().build());
    }
}
