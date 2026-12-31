package com.krs.backend.models;

import com.fasterxml.jackson.annotation.JsonIgnore;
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
@Table(name = "project_negotiation_rounds", schema = "krs_schema")
public class ProjectNegotiationRound {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    @JsonIgnore
    private Project project;

    @Column(name = "round_number", nullable = false)
    private Integer roundNumber;

    @Column(name = "round_date")
    private LocalDate roundDate;

    @Column(name = "letter_no", length = 255)
    private String letterNo;

    @Column(name = "negotiated_amount", precision = 18, scale = 2)
    private BigDecimal negotiatedAmount;

    @Column(name = "negotiated_pct", precision = 10, scale = 2)
    private BigDecimal negotiatedPct;

    @Column(name = "reduction_amount", precision = 18, scale = 2)
    private BigDecimal reductionAmount;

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
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = AppTime.nowDateTime();
    }
}
