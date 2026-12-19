package com.trustdesk.api.answering;

import java.util.List;

import com.trustdesk.api.questionnaire.QuestionStatus;

/**
 * Câu trả lời nháp sau khi đã kiểm tra.
 *
 * @param status   DRAFT nếu mọi thứ hợp lệ, NEEDS_REVIEW nếu có gì cần người xem lại
 * @param warnings lý do cần xem lại, dạng dễ đọc
 */
public record VerifiedDraft(String answer, AnswerType answerType, Confidence confidence, QuestionStatus status,
                            List<VerifiedCitation> citations, List<RejectedCitation> rejectedCitations,
                            List<String> warnings, String model) {
}
