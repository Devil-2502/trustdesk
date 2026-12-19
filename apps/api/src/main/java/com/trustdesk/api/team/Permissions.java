package com.trustdesk.api.team;

import java.util.Arrays;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.trustdesk.api.auth.TenantAccessDeniedException;
import com.trustdesk.api.common.PermissionDeniedException;
import com.trustdesk.api.security.AuthPrincipal;
import com.trustdesk.api.user.Membership;
import com.trustdesk.api.user.MembershipRepository;
import com.trustdesk.api.user.Role;

/**
 * Kiểm tra vai trò của người dùng hiện tại.
 *
 * Đọc role từ database thay vì tin role trong JWT: chủ công ty vừa đổi vai trò của ai đó thì có hiệu lực ngay,
 * không phải chờ token cũ hết hạn.
 */
@Component
public class Permissions {

    private final MembershipRepository memberships;

    public Permissions(MembershipRepository memberships) {
        this.memberships = memberships;
    }

    public AuthPrincipal principal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal;
        }
        throw new TenantAccessDeniedException();
    }

    public Membership current() {
        AuthPrincipal principal = principal();
        return memberships.findByUserIdAndTenantId(principal.userId(), principal.tenantId())
            .orElseThrow(TenantAccessDeniedException::new);
    }

    public Role currentRole() {
        return current().getRole();
    }

    /** @param action mô tả ngắn cho thông báo lỗi, ví dụ "approve answers" */
    public void require(String action, Role... allowed) {
        Role role = currentRole();
        if (Arrays.stream(allowed).noneMatch(r -> r == role)) {
            throw new PermissionDeniedException("Your role (" + role + ") cannot " + action);
        }
    }

    /** Mọi vai trò trừ VIEWER được soạn và sửa câu trả lời. */
    public void requireCanAnswer() {
        require("edit answers", Role.OWNER, Role.REVIEWER, Role.ANSWERER);
    }

    public void requireCanReview() {
        require("approve answers or assign questions", Role.OWNER, Role.REVIEWER);
    }

    public void requireOwner() {
        require("manage team members", Role.OWNER);
    }
}
