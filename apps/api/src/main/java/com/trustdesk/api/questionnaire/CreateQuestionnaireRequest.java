package com.trustdesk.api.questionnaire;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateQuestionnaireRequest(@NotBlank @Size(max = 255) String name) {
}
