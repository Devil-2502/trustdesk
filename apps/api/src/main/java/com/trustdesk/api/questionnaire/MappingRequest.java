package com.trustdesk.api.questionnaire;

import com.trustdesk.api.excel.ColumnMapping;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** @param startRow dòng Excel (tính từ 1) chứa câu hỏi đầu tiên */
public record MappingRequest(
    @NotBlank @Size(max = 100) String sheetName,
    @NotBlank @Pattern(regexp = "[A-Za-z]{1,3}") String questionColumn,
    @NotBlank @Pattern(regexp = "[A-Za-z]{1,3}") String answerColumn,
    @Min(1) @Max(1_048_576) int startRow) {

    ColumnMapping toColumnMapping() {
        return new ColumnMapping(sheetName, questionColumn, answerColumn, startRow);
    }
}
