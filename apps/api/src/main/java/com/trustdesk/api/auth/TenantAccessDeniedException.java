package com.trustdesk.api.auth;

public class TenantAccessDeniedException extends RuntimeException {

    public TenantAccessDeniedException() {
        super("You are not a member of this tenant");
    }
}
