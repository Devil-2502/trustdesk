package com.trustdesk.api.docservice;

/** Không soạn được câu trả lời lúc này: chưa có key, hết quota, LLM lỗi hoặc trả sai định dạng. */
public class DraftUnavailableException extends RuntimeException {

    /** Không nhận được phản hồi: doc-service không chạy, mất kết nối, hoặc bị ngắt giữa chừng. */
    public static final int NO_RESPONSE = -1;
    private static final int UNKNOWN = 0;

    private final int statusCode;

    public DraftUnavailableException(String message) {
        this(message, UNKNOWN);
    }

    /** @param statusCode mã HTTP doc-service trả về, hoặc {@link #NO_RESPONSE} */
    public DraftUnavailableException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public int statusCode() {
        return statusCode;
    }

    /**
     * Có nên thử lại sau ít phút không.
     *
     * 429: hết quota theo phút. 502/504: LLM lỗi tạm thời, gồm cả "model is experiencing high demand".
     * Không có phản hồi: doc-service đang khởi động lại. Còn 503 nghĩa là chưa cấu hình key: thử lại vô ích.
     */
    public boolean isRetryable() {
        return statusCode == 429 || statusCode == 502 || statusCode == 504 || statusCode == NO_RESPONSE;
    }
}
