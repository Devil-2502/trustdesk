package com.trustdesk.api.review;

import com.trustdesk.api.questionnaire.Question;
import com.trustdesk.api.questionnaire.QuestionStatus;

/** Một dòng trong hàng đợi review: đủ để lọc và giao việc, không kèm trích dẫn cho nhẹ. */
public record ReviewItem(Long questionnaireId, String questionnaireName, Long questionId, String location,
                         String text, String answer, QuestionStatus status, String confidence, String answeredBy,
                         int warningCount, Long assigneeId, long version) {

    static ReviewItem from(Question q) {
        var questionnaire = q.getQuestionnaire();
        int rowNumber = q.getRowIndex() + 1;
        String warnings = q.getWarnings();
        return new ReviewItem(questionnaire.getId(), questionnaire.getName(), q.getId(),
            q.getSheetName() + "!" + questionnaire.getAnswerColumn() + rowNumber, q.getText(), q.getAnswer(),
            q.getStatus(), q.getConfidence(), q.getAnsweredBy(),
            warnings == null || warnings.isBlank() ? 0 : warnings.split("\n").length,
            q.getAssigneeId(), q.getVersion());
    }
}
