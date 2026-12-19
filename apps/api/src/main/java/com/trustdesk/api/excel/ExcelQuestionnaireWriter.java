package com.trustdesk.api.excel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

/**
 * Ghi câu trả lời vào file Excel gốc của khách.
 *
 * Mở chính file gốc và chỉ sửa các ô ở cột trả lời, thay vì tạo file mới rồi chép dữ liệu sang.
 * Nhờ vậy mọi thứ khác (định dạng, ô gộp, dropdown, sheet khác, độ rộng cột...) giữ nguyên.
 */
@Component
public class ExcelQuestionnaireWriter {

    public byte[] writeAnswers(InputStream original, String sheetName, String answerColumn, List<AnswerCell> answers) {
        int column = ExcelQuestionnaireReader.columnIndex(answerColumn);
        try (Workbook workbook = WorkbookFactory.create(original);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.getSheet(sheetName);
            if (sheet == null) {
                throw new InvalidSpreadsheetException("Sheet not found: " + sheetName);
            }
            for (AnswerCell answer : answers) {
                if (answer.answer() != null) {
                    answerCell(sheet, answer.rowIndex(), column).setCellValue(answer.answer());
                }
            }
            // Công thức trong file (vd. đếm số câu đã trả lời) sẽ tính lại khi khách mở file
            workbook.setForceFormulaRecalculation(true);
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new InvalidSpreadsheetException("Cannot write the Excel file", e);
        }
    }

    /** Lấy ô có sẵn để giữ định dạng của khách; chưa có thì tạo mới theo định dạng của cả cột. */
    private static Cell answerCell(Sheet sheet, int rowIndex, int column) {
        Row row = sheet.getRow(rowIndex);
        if (row == null) {
            row = sheet.createRow(rowIndex);
        }
        Cell cell = row.getCell(column);
        if (cell == null) {
            cell = row.createCell(column);
            CellStyle columnStyle = sheet.getColumnStyle(column);
            if (columnStyle != null) {
                cell.setCellStyle(columnStyle);
            }
        }
        return cell;
    }
}
