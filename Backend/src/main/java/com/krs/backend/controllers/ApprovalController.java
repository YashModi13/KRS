package com.krs.backend.controllers;

import com.krs.backend.models.Approval;
import com.krs.backend.models.Project;
import com.krs.backend.repositories.ApprovalRepository;
import com.krs.backend.repositories.ProjectRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api")
public class ApprovalController {

    private final ApprovalRepository approvalRepository;
    private final ProjectRepository projectRepository;

    @Value("${app.messages.validation.approval-not-found:Approval entry not found.}")
    private String approvalNotFoundMsg;

    public ApprovalController(ApprovalRepository approvalRepository, ProjectRepository projectRepository) {
        this.approvalRepository = approvalRepository;
        this.projectRepository = projectRepository;
    }

    @Transactional(readOnly = true)
    @GetMapping("/projects/{projectId}/approvals")
    @PreAuthorize("@rbac.canAny('PROJECTS', 'VIEW', 'APPROVALS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getProjectApprovals(@PathVariable Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found."));
        return ResponseEntity.ok(buildApprovalSummaryResponse(project, false));
    }

    @Transactional
    @PostMapping("/projects/{projectId}/approvals")
    @PreAuthorize("@rbac.canAny('APPROVALS', 'CREATE', 'PROJECTS', 'EDIT')")
    public ResponseEntity<Map<String, Object>> createApproval(
            @PathVariable Long projectId,
            @RequestBody Approval approval
    ) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found."));
        approval.setId(null);
        approval.setProject(project);
        if (approval.getStatus() == null || approval.getStatus().isBlank()) {
            approval.setStatus("Approved");
        }
        approvalRepository.save(approval);
        return ResponseEntity.ok(buildApprovalSummaryResponse(project, true));
    }

    @Transactional
    @PutMapping("/approvals/{id}")
    @PreAuthorize("@rbac.canAny('APPROVALS', 'EDIT', 'PROJECTS', 'EDIT')")
    public ResponseEntity<Object> updateApproval(@PathVariable Long id, @RequestBody Approval details) {
        Approval existing = approvalRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(approvalNotFoundMsg));
        existing.setApprovalType(details.getApprovalType());
        existing.setApprovalNumber(details.getApprovalNumber());
        existing.setApprovalDate(details.getApprovalDate());
        existing.setAmount(details.getAmount());
        existing.setTimeLimitExtensionDate(details.getTimeLimitExtensionDate());
        existing.setDescription(details.getDescription());
        if (details.getStatus() != null && !details.getStatus().isBlank()) {
            existing.setStatus(details.getStatus());
        }
        approvalRepository.save(existing);
        return ResponseEntity.ok(buildApprovalSummaryResponse(existing.getProject(), true));
    }

    @Transactional
    @DeleteMapping("/approvals/{id}")
    @PreAuthorize("@rbac.canAny('APPROVALS', 'DELETE', 'PROJECTS', 'EDIT')")
    public ResponseEntity<Map<String, Object>> deleteApproval(@PathVariable Long id) {
        Approval existing = approvalRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(approvalNotFoundMsg));
        Project project = existing.getProject();
        approvalRepository.delete(existing);
        return ResponseEntity.ok(buildApprovalSummaryResponse(project, true));
    }

    private Map<String, Object> buildApprovalSummaryResponse(Project project, boolean syncPendingAmount) {
        List<Approval> approvals = approvalRepository.findByProjectId(project.getId());
        BigDecimal tenderAmount = project.getTenderedCost() != null
                ? project.getTenderedCost()
                : (project.getEstimatedTenderCost() != null ? project.getEstimatedTenderCost() : BigDecimal.ZERO);

        BigDecimal additionalAmount = BigDecimal.ZERO;
        for (Approval a : approvals) {
            if (a.getAmount() != null) {
                additionalAmount = additionalAmount.add(a.getAmount());
            }
        }
        BigDecimal totalEstAmount = tenderAmount.add(additionalAmount);
        if (syncPendingAmount) {
            BigDecimal completed = project.getWorkCompletedAmount() != null ? project.getWorkCompletedAmount() : BigDecimal.ZERO;
            project.setPendingWorkAmount(totalEstAmount.subtract(completed));
            projectRepository.save(project);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("approvals", approvals);
        res.put("tenderAmount", tenderAmount);
        res.put("additionalAmount", additionalAmount);
        res.put("totalEstAmount", totalEstAmount);
        return res;
    }
}
