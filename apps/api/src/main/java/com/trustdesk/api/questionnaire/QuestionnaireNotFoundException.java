package com.trustdesk.api.questionnaire;

public class QuestionnaireNotFoundException extends RuntimeException {

    public QuestionnaireNotFoundException(Long id) {
        super("Questionnaire " + id + " not found");
    }
}
