package com.trustdesk.api.auth;

import com.trustdesk.api.user.Role;

public record MeResponse(Long userId, String email, Long tenantId, String tenantName, Role role) {
}
