package com.krs.backend.models;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "new_tenders", schema = "krs_schema")
public class NewTender {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "department_name_id", nullable = false, length = 2000)
    private String departmentName;

    @Column(name = "date_of_sub")
    private LocalDate dateOfSub;

    @Column(name = "package_no", length = 2000)
    private String packageNo;

    @Column(name = "notice_no", length = 2000)
    private String noticeNo;

    @Column(name = "tender_id", nullable = false)
    private String tenderId;

    @Column(name = "name_of_work", columnDefinition = "TEXT")
    private String nameOfWork;

    @Column(name = "related_to_id")
    private String relatedTo;

    @Column(name = "ref_person_id")
    private String refPerson;

    @Column(name = "tender_fee_no", length = 2000)
    private String tenderFeeNo;

    @Column(name = "tender_fee", precision = 18, scale = 2)
    private BigDecimal tenderFee;

    @Column(name = "tf_dd_in_favour_of", columnDefinition = "TEXT")
    private String tfDdInFavourOf;

    @Column(name = "emd_no", length = 2000)
    private String emdNo;

    @Column(name = "emd_amt", precision = 18, scale = 2)
    private BigDecimal emdAmt;

    @Column(name = "emd_dd_in_favour_of", columnDefinition = "TEXT")
    private String emdDdInFavourOf;

    @Column(name = "emd_status", length = 30)
    private String emdStatus;

    @Column(name = "emd_validity_date")
    private LocalDate emdValidityDate;

    @Column(name = "emd_release_date")
    private LocalDate emdReleaseDate;

    @Column(name = "emd_converted_to_sd")
    private Boolean emdConvertedToSd;

    @Column(name = "emd_conversion_date")
    private LocalDate emdConversionDate;

    @Column(name = "estimated_tender_cost", precision = 18, scale = 2)
    private BigDecimal estimatedTenderCost;

    @Column(name = "tendered_cost", precision = 18, scale = 2)
    private BigDecimal tenderedCost;

    @Column(name = "above_below_percentage", precision = 10, scale = 2)
    private BigDecimal aboveBelowPercentage;

    @Column(name = "tender_result", nullable = false, length = 30)
    private String tenderResult;

    @Column(name = "our_position", length = 30)
    private String ourPosition;

    @Column(name = "submission_status", nullable = false, length = 30)
    private String submissionStatus;

    @Column(name = "last_submission_datetime")
    private LocalDateTime lastSubmissionDatetime;

    @Column(name = "submitted_on")
    private LocalDateTime submittedOn;

    @Column(name = "awarded_project_id")
    private Long awardedProjectId;

    @Column(name = "saved_project_id")
    private Long savedProjectId;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        ZoneId zone = ZoneId.systemDefault();
        createdAt = LocalDateTime.now(zone);
        updatedAt = LocalDateTime.now(zone);
        if (tenderResult == null || tenderResult.isBlank()) {
            tenderResult = "Result Pending";
        }
        if (emdStatus == null || emdStatus.isBlank()) {
            emdStatus = "Pending";
        }
        if (submissionStatus == null || submissionStatus.isBlank()) {
            submissionStatus = "Not Submitted";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now(ZoneId.systemDefault());
    }
}
