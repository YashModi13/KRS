package com.krs.backend.models;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.krs.backend.utils.AppTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "project_documents", schema = "krs_schema")
public class ProjectDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id")
    @JsonIgnore
    private Project project;

    @Column(name = "document_name")
    private String documentName;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "notes")
    private String notes;

    @Column(name = "uploaded_date")
    private LocalDateTime uploadedDate;

    @Column(name = "location_path")
    private String locationPath;

    @Column(name = "create_date")
    private LocalDateTime createdDate;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "update_date")
    private LocalDateTime updateDate;

    @Column(name = "updated_by")
    private String updatedBy;

    @Column(name = "is_active")
    @Builder.Default
    private Boolean isActive = true;

    @Transient
    public String getStorageType() {
        return locationPath != null && locationPath.startsWith("s3://") ? "S3" : "LOCAL";
    }

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = AppTime.nowDateTime();
        if (uploadedDate == null) uploadedDate = now;
        if (createdDate == null) createdDate = now;
        if (updateDate == null) updateDate = now;
        if (isActive == null) isActive = true;
    }

    @PreUpdate
    protected void onUpdate() {
        updateDate = AppTime.nowDateTime();
    }
}
