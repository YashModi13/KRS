package com.krs.backend.services;

import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectNegotiationRound;
import com.krs.backend.utils.AppTime;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Encapsulates List 6 financial & date calculations for Projects:
 * - SD Types (FDR / DD / Online Payment / BG), Full BG & BG MM
 * - EMD converted into SD (with undo preservation)
 * - DLP End Date from Work Completion / Work Order / Site Possession (month-end clamped)
 * - Tender Negotiation (quoted preserved, bidirectional %/amount, multi-round, final contract amount)
 */
public final class ProjectFinancialHelper {

    public static final String SD_MODE_FDR = "FDR";
    public static final String SD_MODE_DD = "DD";
    public static final String SD_MODE_ONLINE = "ONLINE";
    public static final String SD_MODE_BG = "BG";

    public static final String BG_FULL = "FULL_BG";
    public static final String BG_MM = "BG_MM";

    public static final String EMD_CONVERTED_TO_SD = "Converted into SD";

    public static final String DLP_FROM_COMPLETION = "WORK_COMPLETION";
    public static final String DLP_FROM_WORK_ORDER = "WORK_ORDER";
    public static final String DLP_FROM_SITE_POSSESSION = "SITE_POSSESSION";

    public static final String NEG_YES = "Yes";
    public static final String NEG_NO = "No";
    public static final String NEG_PENDING = "Pending";

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private ProjectFinancialHelper() {
    }

    public static String validateAndApplyList6(Project project, List<ProjectNegotiationRound> incomingRounds) {
        String err = validateAndApplySdAndBg(project);
        if (err != null) {
            return err;
        }
        err = validateAndApplyEmdConversion(project);
        if (err != null) {
            return err;
        }
        applyDlpCalculation(project);
        return applyNegotiationCalculation(project, incomingRounds);
    }

    public static String validateAndApplySdAndBg(Project project) {
        String mode = normalizeSdMode(project.getSdMode());
        project.setSdMode(mode);

        // Sync sdRefNo <-> legacy sdFdrNo
        if (hasText(project.getSdRefNo())) {
            project.setSdFdrNo(project.getSdRefNo().trim());
        } else if (hasText(project.getSdFdrNo())) {
            project.setSdRefNo(project.getSdFdrNo().trim());
        }

        if (SD_MODE_BG.equals(mode)) {
            String bgType = BG_MM.equalsIgnoreCase(trimOrEmpty(project.getSdBgType())) ? BG_MM : BG_FULL;
            project.setSdBgType(bgType);
            BigDecimal bgAmt = safe(project.getSdBgAmount());
            if (bgAmt.compareTo(BigDecimal.ZERO) <= 0) {
                bgAmt = safe(project.getSecurityDepositAmount());
                project.setSdBgAmount(bgAmt);
            }
            // Full BG amount IS the SD amount; MM FDR is NEVER added to SD total
            project.setSecurityDepositAmount(bgAmt);

            if (BG_MM.equals(bgType)) {
                BigDecimal mmPct = safe(project.getSdMmPercent());
                if (mmPct.compareTo(BigDecimal.ZERO) < 0 || mmPct.compareTo(HUNDRED) > 0) {
                    return "BG Margin Money % must be between 0 and 100.";
                }
                BigDecimal mmFdrAmt = bgAmt.multiply(mmPct).divide(HUNDRED, 2, RoundingMode.HALF_UP);
                project.setSdMmFdrAmount(mmFdrAmt);
            } else {
                project.setSdMmPercent(null);
                project.setSdMmFdrAmount(null);
                project.setSdMmFdrNo(null);
                project.setSdMmFdrDate(null);
            }
        } else {
            project.setSdBgType(null);
            project.setSdBgAmount(null);
            project.setSdBgDate(null);
            project.setSdMmPercent(null);
            project.setSdMmFdrAmount(null);
            project.setSdMmFdrNo(null);
            project.setSdMmFdrDate(null);
        }

        if (Boolean.TRUE.equals(project.getSdReleased())) {
            if (project.getSdReleaseDate() == null) {
                return "SD Release Date is required when SD Released is checked.";
            }
            project.setSdStatus("Released");
            project.setSdReturnStatus("Released");
        } else if ("Released".equalsIgnoreCase(project.getSdStatus())) {
            project.setSdStatus("Pending");
        } else if (!hasText(project.getSdStatus())) {
            project.setSdStatus("Pending");
        }
        return null;
    }

    public static String validateAndApplyEmdConversion(Project project) {
        if (Boolean.TRUE.equals(project.getEmdConvertedToSd())) {
            if (project.getEmdConversionDate() == null) {
                return "Conversion Date is required when EMD is converted into Security Deposit.";
            }
            if (safe(project.getEmdAmt()).compareTo(BigDecimal.ZERO) <= 0) {
                return "EMD Amount must be greater than 0 to convert into Security Deposit.";
            }
            if (!EMD_CONVERTED_TO_SD.equalsIgnoreCase(project.getEmdStatus()) && hasText(project.getEmdStatus())) {
                project.setEmdPreviousStatus(project.getEmdStatus());
            }
            project.setEmdStatus(EMD_CONVERTED_TO_SD);
            project.setEmdReturnStatus(EMD_CONVERTED_TO_SD);
            project.setEmdReleaseDate(null);
            return null;
        }

        // Undo conversion cleanly if previously converted
        if (EMD_CONVERTED_TO_SD.equalsIgnoreCase(project.getEmdStatus())) {
            String restored = hasText(project.getEmdPreviousStatus()) ? project.getEmdPreviousStatus() : "Pending";
            project.setEmdStatus(restored);
            project.setEmdReturnStatus(restored);
            project.setEmdConversionDate(null);
            project.setEmdPreviousStatus(null);
        }
        return null;
    }

    public static void applyDlpCalculation(Project project) {
        String basis = normalizeDlpBasis(project.getDlpCalculatedFrom());
        project.setDlpCalculatedFrom(basis);

        Integer months = project.getEffectiveDlpMonths();
        if (months != null && months > 0) {
            project.setLiabilityPeriodMonths(months);
            project.setLiabilityPeriodYears(null);
            project.setDefectsLiabilityPeriod(months + " months");
            LocalDate baseDate = resolveDlpBaseDate(project, basis);
            project.setDlpEndedOn(AppTime.plusMonthsClamped(baseDate, months));
        } else {
            project.setDlpEndedOn(null);
        }
    }

    public static LocalDate resolveDlpBaseDate(Project project, String basis) {
        if (DLP_FROM_WORK_ORDER.equals(basis)) {
            return project.getWorkOrderDate();
        }
        if (DLP_FROM_SITE_POSSESSION.equals(basis)) {
            return project.getSitePossessionDate();
        }
        return project.getCompletionDateActual();
    }

    public static String applyNegotiationCalculation(Project project, List<ProjectNegotiationRound> incomingRounds) {
        // Preserve original quoted values forever once captured
        if (project.getQuotedCost() == null && project.getTenderedCost() != null) {
            project.setQuotedCost(project.getTenderedCost());
        }
        if (project.getQuotedAboveBelowPct() == null && project.getAboveBelowPercentage() != null) {
            project.setQuotedAboveBelowPct(project.getAboveBelowPercentage());
        }

        BigDecimal estimated = safe(project.getEstimatedTenderCost());
        BigDecimal quoted = safe(project.getQuotedCost() != null ? project.getQuotedCost() : project.getTenderedCost());

        if (project.getQuotedAboveBelowPct() == null && estimated.compareTo(BigDecimal.ZERO) > 0 && quoted.compareTo(BigDecimal.ZERO) > 0) {
            project.setQuotedAboveBelowPct(calcPct(quoted, estimated));
        }

        String negDone = normalizeNegotiationDone(project.getNegotiationDone());
        project.setNegotiationDone(negDone);

        if (incomingRounds != null) {
            syncNegotiationRounds(project, incomingRounds, estimated, quoted);
        }

        if (!NEG_YES.equals(negDone)) {
            project.setFinalContractAmount(quoted.compareTo(BigDecimal.ZERO) > 0 ? quoted : project.getTenderedCost());
            project.setFinalAboveBelowPct(estimated.compareTo(BigDecimal.ZERO) > 0 && quoted.compareTo(BigDecimal.ZERO) > 0
                    ? calcPct(quoted, estimated)
                    : project.getQuotedAboveBelowPct());
            project.setNegotiationReductionAmount(BigDecimal.ZERO);
            return null;
        }

        // If multi-round entries exist, the latest round is final
        ProjectNegotiationRound latestRound = findLatestRound(project.getNegotiationRounds());
        BigDecimal negAmount = latestRound != null ? latestRound.getNegotiatedAmount() : project.getNegotiatedAmount();
        BigDecimal negPct = latestRound != null ? latestRound.getNegotiatedPct() : project.getNegotiatedAboveBelowPct();
        if (latestRound != null) {
            project.setNegotiationDate(latestRound.getRoundDate());
            project.setNegotiationLetterNo(latestRound.getLetterNo());
        }

        if (negAmount == null && negPct == null) {
            return "Enter either Negotiated Amount or Negotiated % when Negotiation Done is Yes.";
        }
        if (negAmount == null && estimated.compareTo(BigDecimal.ZERO) > 0) {
            negAmount = estimated.multiply(HUNDRED.add(negPct)).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        } else if (negPct == null && estimated.compareTo(BigDecimal.ZERO) > 0 && negAmount != null) {
            negPct = calcPct(negAmount, estimated);
        }
        if (negAmount == null || negAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return "Final Negotiated Amount must be greater than 0.";
        }

        BigDecimal finalPct = estimated.compareTo(BigDecimal.ZERO) > 0 ? calcPct(negAmount, estimated) : negPct;
        BigDecimal reduction = quoted.subtract(negAmount);

        project.setNegotiatedAmount(negAmount);
        project.setNegotiatedAboveBelowPct(finalPct);
        project.setFinalContractAmount(negAmount);
        project.setFinalAboveBelowPct(finalPct);
        project.setNegotiationReductionAmount(reduction);
        return null;
    }

    private static void syncNegotiationRounds(
            Project project,
            List<ProjectNegotiationRound> incomingRounds,
            BigDecimal estimated,
            BigDecimal quoted
    ) {
        if (project.getNegotiationRounds() == null) {
            project.setNegotiationRounds(new ArrayList<>());
        } else {
            project.getNegotiationRounds().clear();
        }
        int roundNo = 1;
        for (ProjectNegotiationRound r : incomingRounds) {
            BigDecimal amt = r.getNegotiatedAmount();
            BigDecimal pct = r.getNegotiatedPct();
            if (amt == null && pct != null && estimated.compareTo(BigDecimal.ZERO) > 0) {
                amt = estimated.multiply(HUNDRED.add(pct)).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            } else if (pct == null && amt != null && estimated.compareTo(BigDecimal.ZERO) > 0) {
                pct = calcPct(amt, estimated);
            }
            BigDecimal reduction = amt != null ? quoted.subtract(amt) : BigDecimal.ZERO;
            ProjectNegotiationRound built = ProjectNegotiationRound.builder()
                    .project(project)
                    .roundNumber(r.getRoundNumber() != null && r.getRoundNumber() > 0 ? r.getRoundNumber() : roundNo)
                    .roundDate(r.getRoundDate())
                    .letterNo(r.getLetterNo())
                    .negotiatedAmount(amt)
                    .negotiatedPct(pct)
                    .reductionAmount(reduction)
                    .remarks(r.getRemarks())
                    .build();
            project.getNegotiationRounds().add(built);
            roundNo++;
        }
    }

    private static ProjectNegotiationRound findLatestRound(List<ProjectNegotiationRound> rounds) {
        if (rounds == null || rounds.isEmpty()) {
            return null;
        }
        return rounds.stream()
                .max(Comparator
                        .comparing((ProjectNegotiationRound r) -> r.getRoundNumber() != null ? r.getRoundNumber() : 0)
                        .thenComparing(r -> r.getRoundDate() != null ? r.getRoundDate() : LocalDate.MIN))
                .orElse(null);
    }

    public static BigDecimal calcPct(BigDecimal amount, BigDecimal estimated) {
        if (estimated == null || estimated.compareTo(BigDecimal.ZERO) <= 0 || amount == null) {
            return BigDecimal.ZERO;
        }
        return amount.subtract(estimated)
                .multiply(HUNDRED)
                .divide(estimated, 2, RoundingMode.HALF_UP);
    }

    private static String normalizeSdMode(String raw) {
        String s = trimOrEmpty(raw).toUpperCase(Locale.ENGLISH);
        if (s.contains("BANK GUARANTEE") || s.equals(SD_MODE_BG)) return SD_MODE_BG;
        if (s.contains("ONLINE")) return SD_MODE_ONLINE;
        if (s.equals(SD_MODE_DD) || s.contains("DEMAND")) return SD_MODE_DD;
        return SD_MODE_FDR;
    }

    private static String normalizeDlpBasis(String raw) {
        String s = trimOrEmpty(raw).toUpperCase(Locale.ENGLISH);
        if (s.contains("WORK_ORDER") || s.contains("WORK ORDER")) return DLP_FROM_WORK_ORDER;
        if (s.contains("POSSESSION")) return DLP_FROM_SITE_POSSESSION;
        return DLP_FROM_COMPLETION;
    }

    private static String normalizeNegotiationDone(String raw) {
        String s = trimOrEmpty(raw).toUpperCase(Locale.ENGLISH);
        if (s.equals("YES")) return NEG_YES;
        if (s.equals("PENDING")) return NEG_PENDING;
        return NEG_NO;
    }

    private static BigDecimal safe(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private static String trimOrEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private static boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
