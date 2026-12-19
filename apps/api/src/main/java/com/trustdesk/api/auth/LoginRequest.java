package com.trustdesk.api.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** tenantId không bắt buộc: bỏ trống thì đăng nhập vào tenant đầu tiên của user. */
public record LoginRequest(
    @NotBlank @Email String email,
    @NotBlank String password,
    Long tenantId) {
}
