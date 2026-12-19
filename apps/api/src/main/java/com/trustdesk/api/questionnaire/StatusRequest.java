package com.trustdesk.api.questionnaire;

import jakarta.validation.constraints.NotNull;

/** @param version như AnswerRequest: để phát hiện hai người cùng thao tác trên một câu */
public record StatusRequest(@NotNull QuestionStatus status, Long version) {
}
