package com.trustdesk.api.questionnaire;

import jakarta.validation.constraints.Size;

/**
 * @param answer  null hoặc rỗng để xóa câu trả lời
 * @param version version của câu hỏi lúc người dùng mở ra; khác version hiện tại thì trả 409
 *                (có người khác vừa sửa). Bỏ trống thì không kiểm tra.
 */
public record AnswerRequest(@Size(max = 10_000) String answer, Long version) {
}
