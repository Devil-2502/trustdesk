package com.trustdesk.api.excel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;

import com.trustdesk.api.support.TestWorkbooks;

/** Round-trip: đọc file gốc -> ghi câu trả lời -> mở lại và kiểm tra cái gì đổi, cái gì giữ nguyên. */
class ExcelQuestionnaireWriterTest {

    private final ExcelQuestionnaireWriter writer = new ExcelQuestionnaireWriter();
    private final ExcelQuestionnaireReader reader = new ExcelQuestionnaireReader();

    private static final List<AnswerCell> ANSWERS = List.of(
        new AnswerCell(3, "Yes"),
        new AnswerCell(4, null),
        new AnswerCell(7, "Yes, AES-256"),
        new AnswerCell(8, "No"));

    @Test
    void writesAnswersIntoTheAnswerColumnOnly() throws IOException {
        try (Workbook result = export(ANSWERS)) {
            Sheet sheet = result.getSheet(TestWorkbooks.SHEET);
            assertThat(text(sheet, 3, 2)).isEqualTo("Yes");
            assertThat(text(sheet, 7, 2)).isEqualTo("Yes, AES-256");
            assertThat(text(sheet, 8, 2)).isEqualTo("No");
            // null = không đụng tới ô
            assertThat(sheet.getRow(4).getCell(2)).isNull();
            // Câu hỏi vẫn y nguyên
            assertThat(text(sheet, 3, 1)).isEqualTo("Is MFA required for administrative access?");
            assertThat(sheet.getRow(8).getCell(1).getCellFormula()).contains("1.2 or higher");
        }
    }

    @Test
    void keepsFormattingMergedCellsDropdownsAndOtherSheets() throws IOException {
        try (Workbook result = export(ANSWERS)) {
            assertThat(result.getNumberOfSheets()).isEqualTo(2);
            assertThat(result.getSheet("Info").getRow(0).getCell(0).getStringCellValue())
                .isEqualTo("Please answer all questions.");

            Sheet sheet = result.getSheet(TestWorkbooks.SHEET);
            assertThat(sheet.getNumMergedRegions()).isEqualTo(3);
            assertThat(sheet.getDataValidations()).hasSize(1);

            Cell highlighted = sheet.getRow(3).getCell(2);
            assertThat(highlighted.getCellStyle().getFillPattern()).isEqualTo(FillPatternType.SOLID_FOREGROUND);
            assertThat(highlighted.getCellStyle().getFillForegroundColor())
                .isEqualTo(IndexedColors.LIGHT_YELLOW.getIndex());
        }
    }

    @Test
    void exportedFileCanBeImportedAgain() {
        byte[] exported = writer.writeAnswers(
            new ByteArrayInputStream(TestWorkbooks.securityQuestionnaire()), TestWorkbooks.SHEET, "C", ANSWERS);

        List<ParsedQuestion> questions = reader.readQuestions(
            new ByteArrayInputStream(exported), new ColumnMapping(TestWorkbooks.SHEET, "B", "C", 3));

        assertThat(questions).hasSize(4);
    }

    @Test
    void acceptsLowercaseAnswerColumn() throws IOException {
        byte[] exported = writer.writeAnswers(new ByteArrayInputStream(TestWorkbooks.securityQuestionnaire()),
            TestWorkbooks.SHEET, "c", List.of(new AnswerCell(3, "Yes")));
        try (Workbook result = WorkbookFactory.create(new ByteArrayInputStream(exported))) {
            assertThat(text(result.getSheet(TestWorkbooks.SHEET), 3, 2)).isEqualTo("Yes");
        }
    }

    @Test
    void rejectsUnknownSheet() {
        assertThatThrownBy(() -> writer.writeAnswers(
                new ByteArrayInputStream(TestWorkbooks.securityQuestionnaire()), "Missing", "C", ANSWERS))
            .isInstanceOf(InvalidSpreadsheetException.class);
    }

    private Workbook export(List<AnswerCell> answers) throws IOException {
        byte[] exported = writer.writeAnswers(
            new ByteArrayInputStream(TestWorkbooks.securityQuestionnaire()), TestWorkbooks.SHEET, "C", answers);
        return WorkbookFactory.create(new ByteArrayInputStream(exported));
    }

    private static String text(Sheet sheet, int row, int column) {
        return sheet.getRow(row).getCell(column).getStringCellValue();
    }
}
