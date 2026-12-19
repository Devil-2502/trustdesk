package com.trustdesk.api.questionnaire;

/**
 * @param rowNumber số dòng như hiển thị trong Excel (tính từ 1)
 * @param location  vị trí ô câu trả lời trong file gốc, ví dụ "Questionnaire!C12"
 */
public record QuestionResponse(Long id, int rowNumber, String location, String text, String answer,
                               QuestionStatus status) {

    static QuestionResponse from(Question question, String answerColumn) {
        int rowNumber = question.getRowIndex() + 1;
        return new QuestionResponse(
            question.getId(),
            rowNumber,
            question.getSheetName() + "!" + answerColumn + rowNumber,
            question.getText(),
            question.getAnswer(),
            question.getStatus());
    }
}
