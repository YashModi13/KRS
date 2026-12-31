package com.krs.backend.services;

import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectDocument;
import com.krs.backend.repositories.ProjectDocumentRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ProjectDocumentService {

    private static final Logger log = LoggerFactory.getLogger(ProjectDocumentService.class);

    private final ProjectDocumentRepository documentRepository;
    private final ProjectRepository projectRepository;
    private final S3StorageService s3StorageService;

    @Value("${file.upload-dir:uploads/documents}")
    private String uploadDir;

    @Value("${aws.s3.documents-prefix:documents}")
    private String documentsS3Prefix;

    @Value("${app.messages.validation.file-empty:Uploaded file cannot be empty.}")
    private String fileEmptyMsg;

    public ProjectDocumentService(ProjectDocumentRepository documentRepository,
                                  ProjectRepository projectRepository,
                                  S3StorageService s3StorageService) {
        this.documentRepository = documentRepository;
        this.projectRepository = projectRepository;
        this.s3StorageService = s3StorageService;
    }

    public List<ProjectDocument> getDocumentsByProjectId(Long projectId) {
        return documentRepository.findByProjectIdAndIsActiveTrueOrderByUploadedDateDesc(projectId);
    }

    public ProjectDocument uploadDocument(Long projectId, MultipartFile file, String documentName, String notes, String currentUser) throws IOException {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found with id: " + projectId));

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(fileEmptyMsg);
        }

        String rawName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "document";
        String originalFilename = extractBaseFilename(rawName);
        validateAllowedExtension(originalFilename);
        String finalDocName = (documentName != null && !documentName.trim().isEmpty())
                ? documentName.trim()
                : originalFilename;

        String userPrefix = (currentUser != null && !currentUser.trim().isEmpty())
                ? currentUser.trim().replaceAll("[^a-zA-Z0-9]", "_")
                : "user";

        String sanitizedFileName = originalFilename.replaceAll("[^a-zA-Z0-9._-]", "_");
        String storedFileName = "project_" + projectId + "_" + userPrefix + "_" + System.currentTimeMillis() + "_" + sanitizedFileName;
        String storedPath = storeDocumentFile(storedFileName, file);

        LocalDateTime now = AppTime.nowDateTime();
        String actor = currentUser != null ? currentUser : "System Admin";
        ProjectDocument doc = ProjectDocument.builder()
                .project(project)
                .documentName(finalDocName.length() > 255 ? finalDocName.substring(0, 255) : finalDocName)
                .fileName(originalFilename.length() > 255 ? originalFilename.substring(0, 255) : originalFilename)
                .notes(notes)
                .locationPath(storedPath)
                .uploadedDate(now)
                .createdDate(now)
                .createdBy(actor)
                .updateDate(now)
                .updatedBy(actor)
                .isActive(true)
                .build();

        try {
            return documentRepository.save(doc);
        } catch (RuntimeException ex) {
            cleanupStoredObject(storedPath);
            throw ex;
        }
    }

    private void cleanupStoredObject(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            return;
        }
        if (s3StorageService.isS3Reference(storedPath)) {
            s3StorageService.deleteObject(s3StorageService.extractKey(storedPath));
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(storedPath).normalize());
        } catch (IOException ioEx) {
            log.warn("Failed to clean up local uploaded file '{}': {}", storedPath, ioEx.getMessage());
        }
    }

    private String storeDocumentFile(String storedFileName, MultipartFile file) throws IOException {
        if (s3StorageService.isEnabled()) {
            String key = s3StorageService.buildSafeKey(documentsS3Prefix, storedFileName);
            return s3StorageService.uploadObject(key, file.getInputStream(), file.getSize(), file.getContentType());
        }
        Path storageDirectory = Paths.get(uploadDir).toAbsolutePath().normalize();
        Files.createDirectories(storageDirectory);

        String candidateFileName = storedFileName;
        int duplicateCounter = 1;
        while (Files.exists(storageDirectory.resolve(candidateFileName))) {
            candidateFileName = duplicateCounter + "_" + storedFileName;
            duplicateCounter++;
        }

        Path targetLocation = storageDirectory.resolve(candidateFileName);
        Files.copy(file.getInputStream(), targetLocation, StandardCopyOption.REPLACE_EXISTING);
        return targetLocation.toString();
    }

    private static final java.util.Set<String> ALLOWED_EXTENSIONS = java.util.Set.of(
            "pdf", "png", "jpg", "jpeg", "webp", "doc", "docx", "xls", "xlsx", "txt", "csv"
    );

    private void validateAllowedExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        String ext = (dot >= 0 && dot < filename.length() - 1)
                ? filename.substring(dot + 1).toLowerCase(java.util.Locale.ROOT)
                : "";
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new IllegalArgumentException("Unsupported file type. Allowed: PDF, images, Office documents, TXT, CSV.");
        }
    }

    private String extractBaseFilename(String rawName) {
        String cleaned = StringUtils.cleanPath(rawName);
        int lastSlash = Math.max(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'));
        String baseName = lastSlash >= 0 ? cleaned.substring(lastSlash + 1) : cleaned;
        return baseName.isBlank() ? "document" : baseName;
    }

    public Resource loadDocumentAsResource(Long documentId) throws IOException {
        ProjectDocument doc = getDocumentById(documentId);
        if (Boolean.FALSE.equals(doc.getIsActive())) {
            throw new IllegalArgumentException("Document not found with id: " + documentId);
        }
        String storedPath = doc.getLocationPath();
        if (storedPath == null || storedPath.isBlank()) {
            throw new FileNotFoundException("No storage path found for document: " + doc.getFileName());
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
        throw new FileNotFoundException("File not found or not readable: " + doc.getFileName());
    }

    public ProjectDocument getDocumentById(Long documentId) {
        return documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found with id: " + documentId));
    }

    public void deleteDocument(Long documentId, String currentUser) {
        ProjectDocument doc = getDocumentById(documentId);
        String storedPath = doc.getLocationPath();
        doc.setIsActive(false);
        doc.setUpdateDate(AppTime.nowDateTime());
        doc.setUpdatedBy(currentUser != null ? currentUser : "System Admin");
        documentRepository.save(doc);
        if (storedPath != null && s3StorageService.isS3Reference(storedPath)) {
            s3StorageService.deleteObject(s3StorageService.extractKey(storedPath));
        }
    }
}
