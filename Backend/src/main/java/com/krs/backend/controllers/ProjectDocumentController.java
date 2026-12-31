package com.krs.backend.controllers;

import com.krs.backend.models.ProjectDocument;
import com.krs.backend.services.ProjectDocumentService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLConnection;
import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/projects")
public class ProjectDocumentController {

    private final ProjectDocumentService documentService;

    public ProjectDocumentController(ProjectDocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping("/{projectId}/documents")
    @PreAuthorize("@rbac.can('PROJECTS', 'VIEW')")
    public ResponseEntity<List<ProjectDocument>> getProjectDocuments(@PathVariable Long projectId) {
        List<ProjectDocument> documents = documentService.getDocumentsByProjectId(projectId);
        return ResponseEntity.ok(documents);
    }

    @PostMapping("/{projectId}/documents/upload")
    @PreAuthorize("@rbac.can('PROJECTS', 'UPLOAD')")
    public ResponseEntity<?> uploadProjectDocument(
            @PathVariable Long projectId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "documentName", required = false) String documentName,
            @RequestParam(value = "notes", required = false) String notes,
            Principal principal) {
        try {
            String currentUser = principal != null ? principal.getName() : "System Admin";
            ProjectDocument uploadedDoc = documentService.uploadDocument(projectId, file, documentName, notes, currentUser);
            return ResponseEntity.ok(uploadedDoc);
        } catch (IllegalArgumentException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "Invalid document upload request";
            return ResponseEntity.badRequest().body(Map.of("error", msg, "message", msg));
        } catch (IOException e) {
            String msg = "Failed to upload document: " + e.getMessage();
            return ResponseEntity.internalServerError().body(Map.of("error", msg, "message", msg));
        }
    }

    @GetMapping("/documents/download/{documentId}")
    @PreAuthorize("@rbac.can('PROJECTS', 'VIEW')")
    public ResponseEntity<Resource> downloadDocument(
            @PathVariable Long documentId,
            @RequestParam(defaultValue = "false") boolean inline) {
        try {
            ProjectDocument doc = documentService.getDocumentById(documentId);
            Resource resource = documentService.loadDocumentAsResource(documentId);
            String downloadName = (doc.getFileName() != null && !doc.getFileName().isBlank())
                    ? doc.getFileName()
                    : doc.getDocumentName();
            String safeFilename = (downloadName != null ? downloadName : "document").replaceAll("[\\r\\n\"\\\\]", "_");
            String guessedType = URLConnection.guessContentTypeFromName(safeFilename);
            String contentType = (guessedType != null && !guessedType.isBlank())
                    ? guessedType
                    : MediaType.APPLICATION_OCTET_STREAM_VALUE;
            boolean safeInline = inline && (contentType.equalsIgnoreCase("application/pdf")
                    || contentType.equalsIgnoreCase("image/png")
                    || contentType.equalsIgnoreCase("image/jpeg")
                    || contentType.equalsIgnoreCase("image/webp"));
            String disposition = (safeInline ? "inline" : "attachment") + "; filename=\"" + safeFilename + "\"";
            MediaType mediaType;
            try {
                mediaType = MediaType.parseMediaType(contentType);
            } catch (IllegalArgumentException ignored) {
                // Fallback safely when guessed MIME type is malformed
                mediaType = MediaType.APPLICATION_OCTET_STREAM;
            }
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                    .body(resource);
        } catch (IOException | IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/documents/{documentId}")
    @PreAuthorize("@rbac.can('PROJECTS', 'DELETE')")
    public ResponseEntity<?> deleteDocument(@PathVariable Long documentId, Principal principal) {
        try {
            String currentUser = principal != null ? principal.getName() : "System Admin";
            documentService.deleteDocument(documentId, currentUser);
            Map<String, Boolean> res = new HashMap<>();
            res.put("success", true);
            return ResponseEntity.ok(res);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
