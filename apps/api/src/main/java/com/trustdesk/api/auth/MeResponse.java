package com.trustdesk.api.auth;

import java.time.Instant;

import com.trustdesk.api.user.Role;

/**
 * @param demo          true nếu đây là một phiên demo (dữ liệu mẫu, tự xoá sau 24 giờ)
 * @param demoExpiresAt lúc phiên demo bị xoá; null với công ty thật
 */
public record MeResponse(Long userId, String email, Long tenantId, String tenantName, Role role, boolean demo,
                         Instant demoExpiresAt) {
}
