package com.trustdesk.api.questionnaire;

import com.trustdesk.api.common.NotFoundException;

public class QuestionNotFoundException extends NotFoundException {

    public QuestionNotFoundException(Long id) {
        super("Question " + id + " not found");
    }
}
