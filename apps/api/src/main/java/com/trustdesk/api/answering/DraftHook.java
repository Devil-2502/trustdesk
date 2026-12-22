package com.trustdesk.api.answering;

import com.trustdesk.api.questionnaire.Question;

/**
 * Cho phép bên gọi (job chạy nền) chen vào quá trình soạn nháp mà không cần biết chi tiết bên trong.
 */
public interface DraftHook {

    DraftHook NONE = new DraftHook() { };

    /**
     * Gọi hai lần: trước khi truy xuất/gọi LLM, và trong transaction lưu ngay trước khi ghi đè câu trả lời.
     * Ném exception để bỏ qua câu này (ví dụ: vừa có người trả lời tay).
     */
    default void check(Question question) {
    }

    /** Gọi trong cùng transaction với việc lưu câu trả lời; ném exception thì câu trả lời cũng không được lưu. */
    default void afterSave(VerifiedDraft result) {
    }
}
