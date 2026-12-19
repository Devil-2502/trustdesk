package com.trustdesk.api.excel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.trustdesk.api.support.TestWorkbooks;

class ExcelQuestionnaireReaderTest {

    private final ExcelQuestionnaireReader reader = new ExcelQuestionnaireReader();
    private final byte[] workbook = TestWorkbooks.securityQuestionnaire();

    @Test
    void listsSheetsInOrder() {
        assertThat(reader.sheetNames(in(workbook))).containsExactly("Info", "Security");
    }

    @Test
    void previewShowsExcelColumnLettersAndRowNumbers() {
        SheetPreview preview = reader.preview(in(workbook), "Security", 3, 26);

        assertThat(preview.sheet()).isEqualTo("Security");
        assertThat(preview.columns()).containsExactly("A", "B", "C", "D");
        assertThat(preview.rows()).extracting(SheetPreview.Row::rowNumber).containsExactly(1, 2, 3);
        assertThat(preview.rows().get(1).cells()).containsExactly("ID", "Question", "Answer", "Comments");
    }

    @Test
    void readsQuestionsSkippingBlanksAndSectionHeaders() {
        List<ParsedQuestion> questions = reader.readQuestions(in(workbook), new ColumnMapping("Security", "B", "C", 3));

        assertThat(questions).extracting(ParsedQuestion::rowIndex).containsExactly(3, 4, 7, 8);
        assertThat(questions).extracting(ParsedQuestion::text).containsExactly(
            "Is MFA required for administrative access?",
            "Are user access rights reviewed quarterly?",
            "Is customer data encrypted at rest?",
            "Is TLS 1.2 or higher used?");
    }

    @Test
    void acceptsLowercaseColumnLetters() {
        assertThat(reader.readQuestions(in(workbook), new ColumnMapping("Security", "b", "c", 4))).hasSize(4);
    }

    @Test
    void rejectsSameQuestionAndAnswerColumn() {
        assertThatThrownBy(() -> reader.readQuestions(in(workbook), new ColumnMapping("Security", "B", "B", 3)))
            .isInstanceOf(InvalidSpreadsheetException.class);
    }

    @Test
    void rejectsUnknownSheet() {
        assertThatThrownBy(() -> reader.readQuestions(in(workbook), new ColumnMapping("Nope", "B", "C", 3)))
            .isInstanceOf(InvalidSpreadsheetException.class)
            .hasMessageContaining("Nope");
    }

    @Test
    void rejectsInvalidColumn() {
        assertThatThrownBy(() -> reader.readQuestions(in(workbook), new ColumnMapping("Security", "B1", "C", 3)))
            .isInstanceOf(InvalidSpreadsheetException.class);
    }

    @Test
    void rejectsFilesThatAreNotExcel() {
        byte[] notExcel = "this is not a spreadsheet".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> reader.sheetNames(in(notExcel))).isInstanceOf(InvalidSpreadsheetException.class);
    }

    private static ByteArrayInputStream in(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }
}
