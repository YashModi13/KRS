package com.krs.backend.models;

import com.krs.backend.utils.AppTime;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "department_rab_fdr_rules", schema = "krs_schema")
public class DepartmentRabFdrRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "department_id", unique = true)
    private Long departmentId;

    @Column(name = "department_name", nullable = false, length = 500)
    private String departmentName;

    @Column(name = "default_fdr_percent", nullable = false, precision = 6, scale = 2)
    private BigDecimal defaultFdrPercent;

    @Column(name = "release_basis", nullable = false, length = 40)
    private String releaseBasis;

    @Column(name = "release_days")
    private Integer releaseDays;

    @Column(name = "release_months")
    private Integer releaseMonths;

    @Column(name = "rule_description", columnDefinition = "TEXT")
    private String ruleDescription;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "updated_by", length = 150)
    private String updatedBy;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.updatedAt = AppTime.nowDateTime();
        if (this.defaultFdrPercent == null) {
            this.defaultFdrPercent = new BigDecimal("5.00");
        }
        if (this.releaseBasis == null || this.releaseBasis.isBlank()) {
            this.releaseBasis = "SUBMISSION_DATE";
        }
    }
}
