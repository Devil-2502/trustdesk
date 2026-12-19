package com.trustdesk.api.excel;

/** @param rowIndex vị trí dòng tính từ 0; answer null nghĩa là giữ nguyên ô trong file gốc */
public record AnswerCell(int rowIndex, String answer) {
}
