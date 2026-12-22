package com.trustdesk.api.jobs;

/** Câu hỏi đã có câu trả lời từ trước khi worker tới lượt: không ghi đè. */
class SkipQuestionException extends RuntimeException {

    SkipQuestionException(String message) {
        super(message);
    }
}
