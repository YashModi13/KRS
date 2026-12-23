package com.krs.backend.models;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "ra_bill_rate_settings", schema = "krs_schema")
public class RaBillRateSettings {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(name = "cgst_rate", nullable = false, precision = 6, scale = 2)
    private BigDecimal cgstRate;

    @Column(name = "sgst_rate", nullable = false, precision = 6, scale = 2)
    private BigDecimal sgstRate;

    @Column(name = "rm_rate", nullable = false, precision = 6, scale = 2)
    private BigDecimal rmRate;

    @Column(name = "tds_rate", nullable = false, precision = 6, scale = 2)
    private BigDecimal tdsRate;

    @Column(name = "labour_cess_rate", nullable = false, precision = 6, scale = 2)
    private BigDecimal labourCessRate;

    @Column(name = "cgst_tds_rate", nullable = false, precision = 6, scale = 2)
    private BigDecimal cgstTdsRate;

    @Column(name = "sgst_tds_rate", nullable = false, precision = 6, scale = 2)
    private BigDecimal sgstTdsRate;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void touchTimestamp() {
        updatedAt = LocalDateTime.now(ZoneId.systemDefault());
    }

    public static RaBillRateSettings createDefaults() {
        return RaBillRateSettings.builder()
                .id(SINGLETON_ID)
                .cgstRate(new BigDecimal("9.00"))
                .sgstRate(new BigDecimal("9.00"))
                .rmRate(new BigDecimal("5.00"))
                .tdsRate(new BigDecimal("2.00"))
                .labourCessRate(new BigDecimal("1.00"))
                .cgstTdsRate(new BigDecimal("1.00"))
                .sgstTdsRate(new BigDecimal("1.00"))
                .build();
    }
}
