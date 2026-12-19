package com.trustdesk.api.common;

/** Người dùng thuộc tenant nhưng vai trò không đủ quyền cho thao tác này (403). */
public class PermissionDeniedException extends RuntimeException {

    public PermissionDeniedException(String message) {
        super(message);
    }
}
