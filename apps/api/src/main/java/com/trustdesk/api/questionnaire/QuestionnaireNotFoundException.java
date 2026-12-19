package com.trustdesk.api.questionnaire;

import com.trustdesk.api.common.NotFoundException;

public class QuestionnaireNotFoundException extends NotFoundException {

    public QuestionnaireNotFoundException(Long id) {
        super("Questionnaire " + id + " not found");
    }
}
