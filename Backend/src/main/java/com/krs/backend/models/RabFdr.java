package com.krs.backend.models;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.krs.backend.utils.AppTime;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "rab_fdrs", schema = "krs_schema")
public class RabFdr {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    @JsonIgnoreProperties({"locations", "raBills", "approvals", "timeLimitItems", "documents", "negotiationRounds", "hibernateLazyInitializer", "handler"})
    private Project project;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ra_bill_id")
    @JsonIgnoreProperties({"project", "hibernateLazyInitializer", "handler"})
    private RaBill raBill;

    @Column(name = "ra_bill_no", nullable = false, length = 255)
    private String raBillNo;

    @Column(name = "ra_bill_date")
    private LocalDate raBillDate;

    @Column(name = "ra_bill_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal raBillAmount;

    @Column(name = "fdr_percent", nullable = false, precision = 6, scale = 2)
    private BigDecimal fdrPercent;

    @Column(name = "fdr_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal fdrAmount;

    @Column(name = "fdr_no", length = 255)
    private String fdrNo;

    @Column(name = "bank_name", length = 255)
    private String bankName;

    @Column(name = "submission_date")
    private LocalDate submissionDate;

    @Column(name = "maturity_date")
    private LocalDate maturityDate;

    @Column(name = "release_due_date")
    private LocalDate releaseDueDate;

    @Column(name = "release_rule_label", length = 500)
    private String releaseRuleLabel;

    @Column(name = "manual_due_date_override", nullable = false)
    private Boolean manualDueDateOverride;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "actual_release_date")
    private LocalDate actualReleaseDate;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = AppTime.nowDateTime();
        this.createdAt = now;
        this.updatedAt = now;
        if (this.status == null || this.status.isBlank()) {
            this.status = "Pending";
        }
        if (this.manualDueDateOverride == null) {
            this.manualDueDateOverride = false;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = AppTime.nowDateTime();
    }
}
