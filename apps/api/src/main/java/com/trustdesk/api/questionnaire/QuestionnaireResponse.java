package com.trustdesk.api.questionnaire;

import java.time.LocalDateTime;

public record QuestionnaireResponse(Long id, String name, LocalDateTime createdAt) {

    static QuestionnaireResponse from(Questionnaire questionnaire) {
        return new QuestionnaireResponse(questionnaire.getId(), questionnaire.getName(), questionnaire.getCreatedAt());
    }
}
