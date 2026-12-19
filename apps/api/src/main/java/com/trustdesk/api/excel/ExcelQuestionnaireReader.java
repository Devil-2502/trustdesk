package com.trustdesk.api.excel;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.springframework.stereotype.Component;

/**
 * Đọc bảng hỏi từ file .xlsx. Không đụng tới database nên test độc lập được.
 */
@Component
public class ExcelQuestionnaireReader {

    static final int MAX_QUESTIONS = 5_000;
    static final int MAX_QUESTION_LENGTH = 10_000;

    public List<String> sheetNames(InputStream in) {
        try (Workbook workbook = open(in)) {
            return sheetNames(workbook);
        } catch (IOException e) {
            throw new InvalidSpreadsheetException("Cannot read the Excel file", e);
        }
    }

    public SheetPreview preview(InputStream in, String sheetName, int maxRows, int maxColumns) {
        try (Workbook workbook = open(in)) {
            Sheet sheet = sheetName == null || sheetName.isBlank()
                ? workbook.getSheetAt(workbook.getActiveSheetIndex())
                : requireSheet(workbook, sheetName);
            CellText text = new CellText(workbook);

            int firstRow = Math.max(0, sheet.getFirstRowNum());
            int lastRow = Math.min(sheet.getLastRowNum(), firstRow + maxRows - 1);

            int width = 1;
            for (int r = firstRow; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row != null) {
                    width = Math.max(width, row.getLastCellNum());
                }
            }
            width = Math.min(width, maxColumns);

            List<String> columns = new ArrayList<>();
            for (int c = 0; c < width; c++) {
                columns.add(CellReference.convertNumToColString(c));
            }

            List<SheetPreview.Row> rows = new ArrayList<>();
            for (int r = firstRow; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                List<String> cells = new ArrayList<>();
                for (int c = 0; c < width; c++) {
                    cells.add(row == null ? "" : text.of(row.getCell(c)));
                }
                rows.add(new SheetPreview.Row(r + 1, cells));
            }
            return new SheetPreview(sheetNames(workbook), sheet.getSheetName(), columns, rows);
        } catch (IOException e) {
            throw new InvalidSpreadsheetException("Cannot read the Excel file", e);
        }
    }

    /**
     * Lấy câu hỏi theo mapping. Bỏ qua ô trống và tiêu đề nhóm (ô gộp ngang nhiều cột).
     */
    public List<ParsedQuestion> readQuestions(InputStream in, ColumnMapping mapping) {
        int questionColumn = columnIndex(mapping.questionColumn());
        int answerColumn = columnIndex(mapping.answerColumn());
        if (questionColumn == answerColumn) {
            throw new InvalidSpreadsheetException("Question and answer columns must be different");
        }
        if (mapping.startRow() < 1) {
            throw new InvalidSpreadsheetException("Start row must be 1 or greater");
        }

        try (Workbook workbook = open(in)) {
            Sheet sheet = requireSheet(workbook, mapping.sheetName());
            CellText text = new CellText(workbook);
            List<CellRangeAddress> merged = sheet.getMergedRegions();

            List<ParsedQuestion> questions = new ArrayList<>();
            for (int r = mapping.startRow() - 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                String question = text.of(row.getCell(questionColumn));
                if (question.isEmpty() || isSectionHeader(merged, r, questionColumn)) {
                    continue;
                }
                if (question.length() > MAX_QUESTION_LENGTH) {
                    throw new InvalidSpreadsheetException("Question in row " + (r + 1) + " is too long");
                }
                questions.add(new ParsedQuestion(r, question));
                if (questions.size() > MAX_QUESTIONS) {
                    throw new InvalidSpreadsheetException("Too many questions (max " + MAX_QUESTIONS + ")");
                }
            }
            return questions;
        } catch (IOException e) {
            throw new InvalidSpreadsheetException("Cannot read the Excel file", e);
        }
    }

    /** "C" -> 2. Chấp nhận chữ thường. */
    static int columnIndex(String column) {
        if (column == null || !column.matches("[A-Za-z]{1,3}")) {
            throw new InvalidSpreadsheetException("Invalid column: " + column);
        }
        return CellReference.convertColStringToIndex(column.toUpperCase());
    }

    /** Tiêu đề nhóm trong bảng hỏi thường là một ô gộp ngang qua nhiều cột. */
    private static boolean isSectionHeader(List<CellRangeAddress> merged, int row, int column) {
        for (CellRangeAddress region : merged) {
            if (region.isInRange(row, column) && region.getLastColumn() > region.getFirstColumn()) {
                return true;
            }
        }
        return false;
    }

    private static Workbook open(InputStream in) throws IOException {
        try {
            return WorkbookFactory.create(in);
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            // POI ném nhiều loại RuntimeException khác nhau cho file hỏng hoặc không phải Excel
            throw new InvalidSpreadsheetException("The file is not a valid .xlsx workbook", e);
        }
    }

    private static Sheet requireSheet(Workbook workbook, String name) {
        Sheet sheet = workbook.getSheet(name);
        if (sheet == null) {
            throw new InvalidSpreadsheetException("Sheet not found: " + name);
        }
        return sheet;
    }

    private static List<String> sheetNames(Workbook workbook) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
            names.add(workbook.getSheetName(i));
        }
        return names;
    }

    /** Lấy chữ hiển thị của ô, giống như người dùng thấy trong Excel (kể cả ô công thức). */
    private static final class CellText {

        private final DataFormatter formatter = new DataFormatter();
        private final FormulaEvaluator evaluator;

        CellText(Workbook workbook) {
            this.evaluator = workbook.getCreationHelper().createFormulaEvaluator();
        }

        String of(Cell cell) {
            if (cell == null) {
                return "";
            }
            try {
                return formatter.formatCellValue(cell, evaluator).trim();
            } catch (RuntimeException e) {
                // Công thức POI không tính được: dùng giá trị đã lưu sẵn trong file
                return formatter.formatCellValue(cell).trim();
            }
        }
    }
}
