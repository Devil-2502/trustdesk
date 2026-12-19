package com.trustdesk.api.questionnaire;

import jakarta.validation.constraints.NotNull;

public record StatusRequest(@NotNull QuestionStatus status) {
}
