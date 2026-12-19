package com.trustdesk.api.questionnaire;

/** Thao tác không hợp lệ với trạng thái hiện tại của câu trả lời (ví dụ AI soạn lại câu đã duyệt). */
public class InvalidAnswerStateException extends RuntimeException {

    public InvalidAnswerStateException(String message) {
        super(message);
    }
}
