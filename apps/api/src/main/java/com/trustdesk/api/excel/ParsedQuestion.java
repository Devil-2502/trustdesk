package com.trustdesk.api.excel;

/** @param rowIndex vị trí dòng tính từ 0 như Apache POI */
public record ParsedQuestion(int rowIndex, String text) {
}
