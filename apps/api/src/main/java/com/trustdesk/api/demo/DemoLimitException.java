package com.trustdesk.api.demo;

/** Bản demo đã dùng hết lượt cho phép (tạo phiên, gọi AI, upload). Trả 429. */
public class DemoLimitException extends RuntimeException {

    public DemoLimitException(String message) {
        super(message);
    }
}
