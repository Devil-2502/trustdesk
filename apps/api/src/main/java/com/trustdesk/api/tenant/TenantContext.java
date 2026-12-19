package com.trustdesk.api.tenant;

import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import com.trustdesk.api.security.AuthPrincipal;

/**
 * Lấy tenant của request hiện tại từ JWT đã được xác thực.
 *
 * Không tự tạo ThreadLocal riêng: SecurityContextHolder vốn đã là ThreadLocal và được Spring
 * dọn sạch sau mỗi request, nên không có rủi ro tenant cũ "dính" sang request khác.
 */
public final class TenantContext {

    private TenantContext() {
    }

    public static Optional<Long> currentTenantId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return Optional.of(principal.tenantId());
        }
        return Optional.empty();
    }

    public static Long requireTenantId() {
        return currentTenantId()
            .orElseThrow(() -> new IllegalStateException("No tenant in the current security context"));
    }
}
