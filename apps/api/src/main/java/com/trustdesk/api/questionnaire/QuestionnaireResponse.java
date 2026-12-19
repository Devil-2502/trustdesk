package com.trustdesk.api.questionnaire;

import java.time.LocalDateTime;

public record QuestionnaireResponse(Long id, String name, QuestionnaireStatus status, String originalFilename,
                                    String sheetName, String questionColumn, String answerColumn,
                                    Integer startRow, LocalDateTime createdAt) {

    static QuestionnaireResponse from(Questionnaire q) {
        return new QuestionnaireResponse(q.getId(), q.getName(), q.getStatus(), q.getOriginalFilename(),
            q.getSheetName(), q.getQuestionColumn(), q.getAnswerColumn(), q.getStartRow(), q.getCreatedAt());
    }
}
