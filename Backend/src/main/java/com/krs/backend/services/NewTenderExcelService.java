package com.krs.backend.services;

import com.krs.backend.models.NewTender;
import com.krs.backend.repositories.NewTenderRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

@Service
public class NewTenderExcelService {

    private static final String[] HEADERS = {
            "Department Name *",
            "Tender ID *",
            "Package No",
            "Notice No",
            "Name of Work *",
            "Related To",
            "Reference Person",
            "TF DD No",
            "TF Amount",
            "TF DD in Favour of",
            "EMD No",
            "EMD Amount",
            "EMD DD in Favour of",
            "EMD Status (Pending/Released/NA)",
            "EMD Validity Date (YYYY-MM-DD)",
            "EMD Release Date (YYYY-MM-DD)",
            "Estimated Cost",
            "Quoted Cost",
            "Above/Below %",
            "Submission Status (Not Submitted/Submitted)",
            "Last Date & Time (YYYY-MM-DD HH:mm)",
            "Submitted On (YYYY-MM-DD HH:mm)",
            "Tender Result (Result Pending/Awarded/Not Awarded)",
            "Our Position (L-1/L-2/...)",
            "Remarks"
    };

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_FMT_DMY = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter DATE_FMT_SLASH = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_FMT_SLASH_SHORT = DateTimeFormatter.ofPattern("d/M/yyyy");
    private static final DateTimeFormatter DATE_FMT_TEXT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DT_FMT_SEC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DT_FMT_ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final DateTimeFormatter DT_FMT_DMY = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
    private static final DateTimeFormatter DT_FMT_SLASH = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final List<DateTimeFormatter> ACCEPTED_DATE_FORMATS = List.of(
            DATE_FMT, DATE_FMT_DMY, DATE_FMT_SLASH, DATE_FMT_SLASH_SHORT, DATE_FMT_TEXT
    );
    private static final List<DateTimeFormatter> ACCEPTED_DATETIME_FORMATS = List.of(
            DT_FMT, DT_FMT_SEC, DT_FMT_ISO, DT_FMT_DMY, DT_FMT_SLASH
    );

    private final NewTenderRepository newTenderRepository;
    private final NewTenderService newTenderService;

    @Value("${app.messages.validation.excel-file-required:Please select a valid .xlsx Excel file.}")
    private String excelFileRequiredMsg;

    public NewTenderExcelService(NewTenderRepository newTenderRepository, NewTenderService newTenderService) {
        this.newTenderRepository = newTenderRepository;
        this.newTenderService = newTenderService;
    }

    public byte[] generateSampleTemplate() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("New Tenders");
            CellStyle headerStyle = createHeaderStyle(workbook);

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, Math.max(18, Math.min(34, HEADERS[i].length() + 4)) * 256);
            }

            Row sampleRow = sheet.createRow(1);
            String[] sample = {
                    "Gujarat PWD", "125999", "PKG-01", "SS/SOE/2026/01",
                    "Construction of School Building", "School", "Ramesh Patel",
                    "DD-1001", "3600", "Executive Engineer PWD",
                    "FDR-2001", "150000", "Executive Engineer PWD",
                    "Pending", "2027-06-30", "",
                    "15000000", "14850000", "-1.00",
                    "Not Submitted", "2027-01-15 17:00", "",
                    "Result Pending", "", "Sample tender row - delete before upload"
            };
            for (int i = 0; i < sample.length; i++) {
                sampleRow.createCell(i).setCellValue(sample[i]);
            }

            Sheet guide = workbook.createSheet("Guide");
            guide.createRow(0).createCell(0).setCellValue("Instructions for Bulk Tender Upload:");
            guide.createRow(1).createCell(0).setCellValue("1. Do not change or reorder the header row in the 'New Tenders' sheet.");
            guide.createRow(2).createCell(0).setCellValue("2. Required columns: Department Name *, Tender ID *, Name of Work *.");
            guide.createRow(3).createCell(0).setCellValue("3. Dates: YYYY-MM-DD (or DD-MM-YYYY). Date & Time: YYYY-MM-DD HH:mm.");
            guide.createRow(4).createCell(0).setCellValue("4. If Submission Status is 'Submitted', 'Submitted On' is required.");
            guide.createRow(5).createCell(0).setCellValue("5. Tender Result can only be set after Submission Status is 'Submitted'.");
            guide.createRow(6).createCell(0).setCellValue("6. If EMD Status is 'Released', 'EMD Release Date' is required.");
            guide.createRow(7).createCell(0).setCellValue("7. Existing Tender IDs are flagged as Duplicate and skipped automatically.");
            guide.setColumnWidth(0, 82 * 256);

            workbook.write(out);
            return out.toByteArray();
        }
    }

    public byte[] exportFilteredTenders(String resultFilter, String emdFilter, String search) throws IOException {
        List<NewTender> tenders = newTenderService.getFilteredTenders(resultFilter, emdFilter, search);
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("New Tenders");
            CellStyle headerStyle = createHeaderStyle(workbook);

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(HEADERS[i].replace(" *", ""));
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, Math.max(16, Math.min(34, HEADERS[i].length() + 4)) * 256);
            }

            int r = 1;
            for (NewTender t : tenders) {
                Row row = sheet.createRow(r++);
                writeTenderRow(row, t);
            }

            workbook.write(out);
            return out.toByteArray();
        }
    }

    public Map<String, Object> previewImport(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(excelFileRequiredMsg);
        }
        String name = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase(Locale.ENGLISH) : "";
        if (!name.endsWith(".xlsx") && !name.endsWith(".xls")) {
            throw new IllegalArgumentException(excelFileRequiredMsg);
        }

        Set<String> seenInFile = new HashSet<>();
        List<Map<String, Object>> previewRows = new ArrayList<>();
        int validCount = 0;
        int duplicateCount = 0;
        int errorCount = 0;

        DataFormatter formatter = new DataFormatter();
        FormulaEvaluator evaluator;
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new IllegalArgumentException("Excel file contains no worksheets.");
            }
            Sheet sheet = workbook.getSheetAt(0);
            if (sheet == null || sheet.getLastRowNum() < 1) {
                throw new IllegalArgumentException("Excel file is empty or missing data rows.");
            }
            evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            Set<String> fileTenderIdsLower = collectFileTenderIds(sheet, formatter, evaluator);
            Set<String> existingTenderIds = loadExistingTenderIdsBatched(fileTenderIdsLower);

            int lastRow = sheet.getLastRowNum();
            for (int i = 1; i <= lastRow; i++) {
                Row row = sheet.getRow(i);
                if (isRowEmpty(row, formatter)) {
                    continue;
                }
                Map<String, Object> evaluated = parseAndValidateRow(row, i + 1, formatter, evaluator, existingTenderIds, seenInFile);
                String status = String.valueOf(evaluated.get("status"));
                if ("VALID".equals(status)) {
                    validCount++;
                } else if ("DUPLICATE".equals(status)) {
                    duplicateCount++;
                } else {
                    errorCount++;
                }
                previewRows.add(evaluated);
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("totalRows", previewRows.size());
        response.put("validCount", validCount);
        response.put("duplicateCount", duplicateCount);
        response.put("errorCount", errorCount);
        response.put("rows", previewRows);
        return response;
    }

    @Transactional
    public Map<String, Object> confirmImport(List<NewTender> rows) {
        int savedCount = 0;
        int skippedCount = 0;
        List<String> errors = new ArrayList<>();

        if (rows != null) {
            for (NewTender item : rows) {
                if (item == null || isBlank(item.getTenderId())) {
                    skippedCount++;
                    continue;
                }
                String trimmedId = item.getTenderId().trim();
                if (newTenderRepository.findByTenderIdIgnoreCase(trimmedId).isPresent()) {
                    skippedCount++;
                    continue;
                }
                try {
                    item.setId(null);
                    item.setAwardedProjectId(null);
                    item.setSavedProjectId(null);
                    newTenderService.createTender(item);
                    savedCount++;
                } catch (IllegalArgumentException ex) {
                    errors.add("Tender #" + trimmedId + ": " + ex.getMessage());
                    skippedCount++;
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("savedCount", savedCount);
        result.put("skippedCount", skippedCount);
        result.put("errors", errors);
        result.put("message", "Imported " + savedCount + " tender(s) successfully"
                + (skippedCount > 0 ? " (" + skippedCount + " skipped)." : "."));
        return result;
    }

    private Set<String> collectFileTenderIds(Sheet sheet, DataFormatter formatter, FormulaEvaluator evaluator) {
        Set<String> ids = new HashSet<>();
        int lastRow = sheet.getLastRowNum();
        for (int i = 1; i <= lastRow; i++) {
            Row row = sheet.getRow(i);
            if (row == null) continue;
            String id = readStr(row, 1, formatter, evaluator);
            if (!isBlank(id)) {
                ids.add(id.trim().toLowerCase(Locale.ENGLISH));
            }
        }
        return ids;
    }

    private Set<String> loadExistingTenderIdsBatched(Set<String> idsLower) {
        if (idsLower.isEmpty()) {
            return Set.of();
        }
        Set<String> existing = new HashSet<>();
        List<String> all = new ArrayList<>(idsLower);
        int batchSize = 500;
        for (int i = 0; i < all.size(); i += batchSize) {
            List<String> chunk = all.subList(i, Math.min(i + batchSize, all.size()));
            existing.addAll(newTenderRepository.findExistingTenderIdsLower(chunk));
        }
        return existing;
    }

    private Map<String, Object> parseAndValidateRow(
            Row row,
            int displayRowNum,
            DataFormatter formatter,
            FormulaEvaluator evaluator,
            Set<String> existingTenderIds,
            Set<String> seenInFile
    ) {
        List<String> messages = new ArrayList<>();
        NewTender tender = new NewTender();

        tender.setDepartmentName(readStr(row, 0, formatter, evaluator));
        tender.setTenderId(readStr(row, 1, formatter, evaluator));
        tender.setPackageNo(readStr(row, 2, formatter, evaluator));
        tender.setNoticeNo(readStr(row, 3, formatter, evaluator));
        tender.setNameOfWork(readStr(row, 4, formatter, evaluator));
        tender.setRelatedTo(readStr(row, 5, formatter, evaluator));
        tender.setRefPerson(readStr(row, 6, formatter, evaluator));
        tender.setTenderFeeNo(readStr(row, 7, formatter, evaluator));
        tender.setTenderFee(parseDecimalCell(row, 8, formatter, evaluator, "TF Amount", messages));
        tender.setTfDdInFavourOf(readStr(row, 9, formatter, evaluator));
        tender.setEmdNo(readStr(row, 10, formatter, evaluator));
        tender.setEmdAmt(parseDecimalCell(row, 11, formatter, evaluator, "EMD Amount", messages));
        tender.setEmdDdInFavourOf(readStr(row, 12, formatter, evaluator));
        tender.setEmdStatus(defaultIfBlank(readStr(row, 13, formatter, evaluator), "Pending"));
        tender.setEmdValidityDate(parseDateCell(row, 14, formatter, evaluator, "EMD Validity Date", messages));
        tender.setEmdReleaseDate(parseDateCell(row, 15, formatter, evaluator, "EMD Release Date", messages));
        tender.setEstimatedTenderCost(parseDecimalCell(row, 16, formatter, evaluator, "Estimated Cost", messages));
        tender.setTenderedCost(parseDecimalCell(row, 17, formatter, evaluator, "Quoted Cost", messages));
        tender.setAboveBelowPercentage(parseDecimalCell(row, 18, formatter, evaluator, "Above/Below %", messages));
        tender.setSubmissionStatus(defaultIfBlank(readStr(row, 19, formatter, evaluator), "Not Submitted"));
        tender.setLastSubmissionDatetime(parseDateTimeCell(row, 20, formatter, evaluator, "Last Date & Time", messages));
        tender.setSubmittedOn(parseDateTimeCell(row, 21, formatter, evaluator, "Submitted On", messages));
        tender.setTenderResult(defaultIfBlank(readStr(row, 22, formatter, evaluator), "Result Pending"));
        tender.setOurPosition(readStr(row, 23, formatter, evaluator));
        tender.setRemarks(readStr(row, 24, formatter, evaluator));

        boolean isDuplicate = false;
        if (isBlank(tender.getDepartmentName())) {
            messages.add("Department Name is required.");
        }
        if (isBlank(tender.getTenderId())) {
            messages.add("Tender ID is required.");
        } else {
            String key = tender.getTenderId().trim().toLowerCase(Locale.ENGLISH);
            if (existingTenderIds.contains(key)) {
                isDuplicate = true;
                messages.add("Tender ID already exists in database (will be skipped).");
            } else if (!seenInFile.add(key)) {
                isDuplicate = true;
                messages.add("Duplicate Tender ID inside Excel file (will be skipped).");
            }
        }
        if (isBlank(tender.getNameOfWork())) {
            messages.add("Name of Work is required.");
        }

        if (messages.isEmpty()) {
            try {
                newTenderService.validateAndNormalize(tender);
            } catch (IllegalArgumentException ex) {
                messages.add(ex.getMessage());
            }
        }

        String status = "VALID";
        if (isDuplicate) {
            status = "DUPLICATE";
        } else if (!messages.isEmpty()) {
            status = "ERROR";
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rowNumber", displayRowNum);
        result.put("status", status);
        result.put("messages", messages);
        result.put("data", tender);
        return result;
    }

    private void writeTenderRow(Row row, NewTender t) {
        int c = 0;
        row.createCell(c++).setCellValue(str(t.getDepartmentName()));
        row.createCell(c++).setCellValue(str(t.getTenderId()));
        row.createCell(c++).setCellValue(str(t.getPackageNo()));
        row.createCell(c++).setCellValue(str(t.getNoticeNo()));
        row.createCell(c++).setCellValue(str(t.getNameOfWork()));
        row.createCell(c++).setCellValue(str(t.getRelatedTo()));
        row.createCell(c++).setCellValue(str(t.getRefPerson()));
        row.createCell(c++).setCellValue(str(t.getTenderFeeNo()));
        setNumeric(row.createCell(c++), t.getTenderFee());
        row.createCell(c++).setCellValue(str(t.getTfDdInFavourOf()));
        row.createCell(c++).setCellValue(str(t.getEmdNo()));
        setNumeric(row.createCell(c++), t.getEmdAmt());
        row.createCell(c++).setCellValue(str(t.getEmdDdInFavourOf()));
        row.createCell(c++).setCellValue(str(t.getEmdStatus()));
        row.createCell(c++).setCellValue(t.getEmdValidityDate() != null ? t.getEmdValidityDate().format(DATE_FMT) : "");
        row.createCell(c++).setCellValue(t.getEmdReleaseDate() != null ? t.getEmdReleaseDate().format(DATE_FMT) : "");
        setNumeric(row.createCell(c++), t.getEstimatedTenderCost());
        setNumeric(row.createCell(c++), t.getTenderedCost());
        setNumeric(row.createCell(c++), t.getAboveBelowPercentage());
        row.createCell(c++).setCellValue(str(t.getSubmissionStatus()));
        row.createCell(c++).setCellValue(t.getLastSubmissionDatetime() != null ? t.getLastSubmissionDatetime().format(DT_FMT) : "");
        row.createCell(c++).setCellValue(t.getSubmittedOn() != null ? t.getSubmittedOn().format(DT_FMT) : "");
        row.createCell(c++).setCellValue(str(t.getTenderResult()));
        row.createCell(c++).setCellValue(str(t.getOurPosition()));
        row.createCell(c).setCellValue(str(t.getRemarks()));
    }

    private CellStyle createHeaderStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        return style;
    }

    private boolean isRowEmpty(Row row, DataFormatter formatter) {
        if (row == null) {
            return true;
        }
        for (int i = 0; i < HEADERS.length; i++) {
            String val = readStr(row, i, formatter, null);
            if (!isBlank(val)) {
                return false;
            }
        }
        return true;
    }

    private String readStr(Row row, int col, DataFormatter formatter, FormulaEvaluator evaluator) {
        Cell cell = row.getCell(col);
        if (cell == null) {
            return null;
        }
        String val = (evaluator != null ? formatter.formatCellValue(cell, evaluator) : formatter.formatCellValue(cell)).trim();
        return val.isEmpty() ? null : val;
    }

    private BigDecimal parseDecimalCell(Row row, int col, DataFormatter formatter, FormulaEvaluator evaluator, String label, List<String> errors) {
        String raw = readStr(row, col, formatter, evaluator);
        if (raw == null) {
            return null;
        }
        try {
            return new BigDecimal(raw.replace(",", "").replace("₹", "").trim());
        } catch (NumberFormatException ex) {
            errors.add("Invalid number for " + label + ": '" + raw + "'.");
            return null;
        }
    }

    private LocalDate parseDateCell(Row row, int col, DataFormatter formatter, FormulaEvaluator evaluator, String label, List<String> errors) {
        Cell cell = row.getCell(col);
        if (cell == null) {
            return null;
        }
        if ((cell.getCellType() == CellType.NUMERIC || (cell.getCellType() == CellType.FORMULA && cell.getCachedFormulaResultType() == CellType.NUMERIC))
                && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        String raw = readStr(row, col, formatter, evaluator);
        if (raw == null) {
            return null;
        }
        for (DateTimeFormatter fmt : ACCEPTED_DATE_FORMATS) {
            try {
                return LocalDate.parse(raw, fmt);
            } catch (DateTimeParseException ignored) {
                // Try next accepted date pattern
            }
        }
        errors.add("Invalid date for " + label + ": '" + raw + "' (use YYYY-MM-DD or DD-MM-YYYY).");
        return null;
    }

    private LocalDateTime parseDateTimeCell(Row row, int col, DataFormatter formatter, FormulaEvaluator evaluator, String label, List<String> errors) {
        Cell cell = row.getCell(col);
        if (cell == null) {
            return null;
        }
        if ((cell.getCellType() == CellType.NUMERIC || (cell.getCellType() == CellType.FORMULA && cell.getCachedFormulaResultType() == CellType.NUMERIC))
                && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue();
        }
        String raw = readStr(row, col, formatter, evaluator);
        if (raw == null) {
            return null;
        }
        for (DateTimeFormatter fmt : ACCEPTED_DATETIME_FORMATS) {
            try {
                return LocalDateTime.parse(raw, fmt);
            } catch (DateTimeParseException ignored) {
                // Try next accepted date-time pattern
            }
        }
        for (DateTimeFormatter fmt : ACCEPTED_DATE_FORMATS) {
            try {
                return LocalDate.parse(raw, fmt).atStartOfDay();
            } catch (DateTimeParseException ignored) {
                // Try next accepted date-only pattern
            }
        }
        errors.add("Invalid date/time for " + label + ": '" + raw + "' (use YYYY-MM-DD HH:mm).");
        return null;
    }

    private void setNumeric(Cell cell, BigDecimal val) {
        if (val != null) {
            cell.setCellValue(val.doubleValue());
        } else {
            cell.setCellValue("");
        }
    }

    private String str(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        char first = s.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + s;
        }
        return s;
    }

    private String defaultIfBlank(String s, String fallback) {
        return isBlank(s) ? fallback : s.trim();
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
