package com.trustdesk.api.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Tạo file Excel giả lập một bảng hỏi bảo mật thật, ngay trong test.
 *
 * Sheet "Security":
 *   dòng 1  tiêu đề, gộp A1:D1
 *   dòng 2  header: ID | Question | Answer | Comments
 *   dòng 3  tiêu đề nhóm "1. Access Control", gộp A3:D3
 *   dòng 4  1.1  Is MFA required for administrative access?
 *   dòng 5  1.2  Are user access rights reviewed quarterly?
 *   dòng 6  (trống)
 *   dòng 7  tiêu đề nhóm "2. Encryption" nằm ngay ở cột câu hỏi, gộp B7:D7
 *   dòng 8  2.1  Is customer data encrypted at rest?
 *   dòng 9  2.2  công thức ="Is TLS "&"1.2 or higher used?"
 * Cột C có dropdown Yes/No/N/A; ô C4 có sẵn nền vàng (để test export giữ định dạng).
 */
public final class TestWorkbooks {

    public static final String SHEET = "Security";

    private TestWorkbooks() {
    }

    public static byte[] securityQuestionnaire() {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            workbook.createSheet("Info").createRow(0).createCell(0).setCellValue("Please answer all questions.");

            Sheet sheet = workbook.createSheet(SHEET);
            sheet.createRow(0).createCell(0).setCellValue("Vendor Security Questionnaire");
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 3));

            Row header = sheet.createRow(1);
            String[] titles = {"ID", "Question", "Answer", "Comments"};
            for (int i = 0; i < titles.length; i++) {
                header.createCell(i).setCellValue(titles[i]);
            }

            sheet.createRow(2).createCell(0).setCellValue("1. Access Control");
            sheet.addMergedRegion(new CellRangeAddress(2, 2, 0, 3));

            question(sheet, 3, "1.1", "Is MFA required for administrative access?");
            CellStyle highlighted = workbook.createCellStyle();
            highlighted.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
            highlighted.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            sheet.getRow(3).createCell(2).setCellStyle(highlighted);

            question(sheet, 4, "1.2", "Are user access rights reviewed quarterly?");

            sheet.createRow(6).createCell(1).setCellValue("2. Encryption");
            sheet.addMergedRegion(new CellRangeAddress(6, 6, 1, 3));

            question(sheet, 7, "2.1", "Is customer data encrypted at rest?");
            Row formula = sheet.createRow(8);
            formula.createCell(0).setCellValue("2.2");
            formula.createCell(1).setCellFormula("\"Is TLS \"&\"1.2 or higher used?\"");

            DataValidationHelper helper = sheet.getDataValidationHelper();
            DataValidation dropdown = helper.createValidation(
                helper.createExplicitListConstraint(new String[] {"Yes", "No", "N/A"}),
                new CellRangeAddressList(3, 8, 2, 2));
            sheet.addValidationData(dropdown);

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void question(Sheet sheet, int rowIndex, String id, String text) {
        Row row = sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(id);
        row.createCell(1).setCellValue(text);
    }
}
