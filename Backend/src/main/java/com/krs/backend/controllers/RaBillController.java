package com.krs.backend.controllers;

import com.krs.backend.models.RaBill;
import com.krs.backend.models.RaBillRateSettings;
import com.krs.backend.services.RaBillService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/ra-bills")
public class RaBillController {

    private final RaBillService raBillService;

    public RaBillController(RaBillService raBillService) {
        this.raBillService = raBillService;
    }

    @GetMapping
    @PreAuthorize("@rbac.can('RA_BILLS', 'VIEW')")
    public ResponseEntity<List<RaBill>> getAllRaBills(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search) {
        return ResponseEntity.ok(raBillService.getAllRaBills(projectId, status, search));
    }

    @GetMapping("/active-projects")
    @PreAuthorize("@rbac.can('RA_BILLS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getActiveProjectsWithBills(
            @RequestParam(defaultValue = "active") String scope,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "25") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return ResponseEntity.ok(raBillService.getProjectBillSummaries(scope, search, limit, offset));
    }

    @GetMapping("/default-rates")
    @PreAuthorize("@rbac.canAny('RA_BILLS', 'VIEW', 'SETTINGS', 'VIEW')")
    public ResponseEntity<RaBillRateSettings> getDefaultRates() {
        return ResponseEntity.ok(raBillService.getDefaultRates());
    }

    @PutMapping("/default-rates")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT')")
    public ResponseEntity<RaBillRateSettings> updateDefaultRates(@RequestBody RaBillRateSettings settings) {
        return ResponseEntity.ok(raBillService.updateDefaultRates(settings));
    }

    @GetMapping("/project/{projectId}")
    @PreAuthorize("@rbac.can('RA_BILLS', 'VIEW')")
    public ResponseEntity<List<RaBill>> getRaBillsByProject(@PathVariable Long projectId) {
        return ResponseEntity.ok(raBillService.getRaBillsByProject(projectId));
    }

    @GetMapping("/project/{projectId}/next-template")
    @PreAuthorize("@rbac.can('RA_BILLS', 'VIEW')")
    public ResponseEntity<RaBill> getNextBillTemplate(@PathVariable Long projectId) {
        return ResponseEntity.ok(raBillService.buildNextBillTemplate(projectId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.can('RA_BILLS', 'VIEW')")
    public ResponseEntity<RaBill> getRaBillById(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(raBillService.getRaBillById(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/project/{projectId}")
    @PreAuthorize("@rbac.can('RA_BILLS', 'CREATE')")
    public ResponseEntity<Object> createRaBill(@PathVariable Long projectId, @RequestBody RaBill bill) {
        try {
            RaBill saved = raBillService.createRaBill(projectId, bill);
            return ResponseEntity.ok(saved);
        } catch (IllegalArgumentException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "Invalid RA Bill request";
            return ResponseEntity.badRequest().body(Map.of("error", msg, "message", msg));
        }
    }

    @PutMapping("/{id}")
    @PreAuthorize("@rbac.can('RA_BILLS', 'EDIT')")
    public ResponseEntity<Object> updateRaBill(@PathVariable Long id, @RequestBody RaBill bill) {
        try {
            RaBill updated = raBillService.updateRaBill(id, bill);
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "Invalid RA Bill request";
            if (msg.startsWith("RA Bill not found")) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.badRequest().body(Map.of("error", msg, "message", msg));
        }
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@rbac.can('RA_BILLS', 'DELETE')")
    public ResponseEntity<Map<String, Boolean>> deleteRaBill(@PathVariable Long id) {
        try {
            raBillService.deleteRaBill(id);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/{id}/upload")
    @PreAuthorize("@rbac.can('RA_BILLS', 'UPLOAD')")
    public ResponseEntity<Object> uploadBillCopy(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file) {
        try {
            RaBill updated = raBillService.uploadBillCopy(id, file);
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "Invalid RA Bill request";
            return ResponseEntity.badRequest().body(Map.of("error", msg, "message", msg));
        } catch (IOException e) {
            String msg = "Failed to upload RA bill copy: " + e.getMessage();
            return ResponseEntity.internalServerError().body(Map.of("error", msg, "message", msg));
        }
    }

    @GetMapping("/{id}/download")
    @PreAuthorize("@rbac.can('RA_BILLS', 'VIEW')")
    public ResponseEntity<Resource> downloadBillCopy(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean inline) {
        try {
            RaBill bill = raBillService.getRaBillById(id);
            Resource resource = raBillService.loadBillCopyAsResource(id);
            String filename = bill.getBillFileName() != null ? bill.getBillFileName() : "ra-bill-copy.pdf";
            String safeFilename = filename.replaceAll("[\\r\\n\"\\\\]", "_");
            String contentType = bill.getBillFileContentType() != null && !bill.getBillFileContentType().isBlank()
                    ? bill.getBillFileContentType()
                    : MediaType.APPLICATION_OCTET_STREAM_VALUE;
            MediaType mediaType;
            try {
                mediaType = MediaType.parseMediaType(contentType);
            } catch (IllegalArgumentException ignored) {
                // Fallback safely when stored content type is invalid
                mediaType = MediaType.APPLICATION_OCTET_STREAM;
            }
            String resolvedMime = mediaType.getType() + "/" + mediaType.getSubtype();
            boolean safeInline = inline && (resolvedMime.equalsIgnoreCase("application/pdf")
                    || resolvedMime.equalsIgnoreCase("image/png")
                    || resolvedMime.equalsIgnoreCase("image/jpeg")
                    || resolvedMime.equalsIgnoreCase("image/webp"));
            String disposition = (safeInline ? "inline" : "attachment") + "; filename=\"" + safeFilename + "\"";
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                    .body(resource);
        } catch (IOException | IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/{id}/file")
    @PreAuthorize("@rbac.can('RA_BILLS', 'DELETE')")
    public ResponseEntity<Object> removeBillCopy(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(raBillService.removeBillCopy(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
