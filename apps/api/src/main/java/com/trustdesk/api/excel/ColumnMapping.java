package com.trustdesk.api.excel;

/**
 * Cách đọc câu hỏi từ một sheet.
 *
 * @param startRow số dòng Excel (tính từ 1) của câu hỏi đầu tiên, tức dòng ngay dưới tiêu đề
 */
public record ColumnMapping(String sheetName, String questionColumn, String answerColumn, int startRow) {
}
