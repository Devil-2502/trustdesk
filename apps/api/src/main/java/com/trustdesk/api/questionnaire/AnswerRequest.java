package com.trustdesk.api.questionnaire;

import jakarta.validation.constraints.Size;

/** answer null hoặc rỗng để xóa câu trả lời. */
public record AnswerRequest(@Size(max = 10_000) String answer) {
}
