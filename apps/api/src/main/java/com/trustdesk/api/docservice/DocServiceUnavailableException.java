package com.trustdesk.api.docservice;

/** Không gọi được doc-service, hoặc doc-service lỗi nội bộ. */
public class DocServiceUnavailableException extends RuntimeException {

    public DocServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
