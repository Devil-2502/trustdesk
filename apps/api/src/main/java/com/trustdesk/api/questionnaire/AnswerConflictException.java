package com.trustdesk.api.questionnaire;

/** Câu trả lời đã bị người khác thay đổi sau khi người dùng mở ra. */
public class AnswerConflictException extends RuntimeException {

    public AnswerConflictException() {
        super("This answer was changed by someone else. Reload to see the latest version.");
    }
}
