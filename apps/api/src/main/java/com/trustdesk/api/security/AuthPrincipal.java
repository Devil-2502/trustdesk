package com.trustdesk.api.security;

import com.trustdesk.api.user.Role;

/** Người dùng đã đăng nhập, lấy từ JWT. Không cần truy vấn database ở mỗi request. */
public record AuthPrincipal(Long userId, Long tenantId, Role role) {
}
