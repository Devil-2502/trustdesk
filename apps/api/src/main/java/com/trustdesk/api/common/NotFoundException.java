package com.trustdesk.api.common;

/** Tài nguyên không tồn tại hoặc thuộc tenant khác: cả hai đều trả 404 như nhau. */
public abstract class NotFoundException extends RuntimeException {

    protected NotFoundException(String message) {
        super(message);
    }
}
