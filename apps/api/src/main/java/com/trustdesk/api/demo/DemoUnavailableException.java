package com.trustdesk.api.demo;

/** Demo đang bật nhưng dữ liệu mẫu chưa nạp xong. Trả 503. */
public class DemoUnavailableException extends RuntimeException {

    public DemoUnavailableException(String message) {
        super(message);
    }
}
