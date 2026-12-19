package com.trustdesk.api.questionnaire;

import java.util.Arrays;
import java.util.List;

/**
 * @param rowNumber  số dòng như hiển thị trong Excel (tính từ 1)
 * @param location   vị trí ô câu trả lời trong file gốc, ví dụ "Questionnaire!C12"
 * @param answerType YES, NO, PARTIAL, NOT_ENOUGH_INFORMATION (null nếu chưa có câu trả lời của AI)
 * @param confidence HIGH, MEDIUM, LOW do hệ thống tính; null nếu người sửa tay
 * @param answeredBy AI hoặc HUMAN
 * @param warnings   lý do cần người xem lại
 * @param version    gửi kèm khi sửa để phát hiện người khác vừa sửa cùng câu
 */
public record QuestionResponse(Long id, int rowNumber, String location, String text, String answer,
                               QuestionStatus status, String answerType, String confidence, String answeredBy,
                               List<String> warnings, List<CitationResponse> citations, long version,
                               Long assigneeId) {

    static QuestionResponse from(Question question, String answerColumn, List<AnswerCitation> citations) {
        int rowNumber = question.getRowIndex() + 1;
        List<String> warnings = question.getWarnings() == null || question.getWarnings().isBlank()
            ? List.of()
            : Arrays.stream(question.getWarnings().split("\n")).filter(w -> !w.isBlank()).toList();
        return new QuestionResponse(
            question.getId(),
            rowNumber,
            question.getSheetName() + "!" + answerColumn + rowNumber,
            question.getText(),
            question.getAnswer(),
            question.getStatus(),
            question.getAnswerType(),
            question.getConfidence(),
            question.getAnsweredBy(),
            warnings,
            citations.stream().map(CitationResponse::from).toList(),
            question.getVersion(),
            question.getAssigneeId());
    }
}
