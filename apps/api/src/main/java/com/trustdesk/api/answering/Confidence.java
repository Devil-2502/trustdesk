package com.trustdesk.api.answering;

/**
 * Độ tin cậy tính từ kết quả kiểm tra trích dẫn, KHÔNG phải do LLM tự đánh giá
 * (LLM thường tự tin quá mức).
 */
public enum Confidence {
    HIGH, MEDIUM, LOW
}
