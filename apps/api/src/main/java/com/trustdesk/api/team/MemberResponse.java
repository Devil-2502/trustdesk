package com.trustdesk.api.team;

import com.trustdesk.api.user.Membership;
import com.trustdesk.api.user.Role;

/** @param you true nếu đây là chính người đang đăng nhập */
public record MemberResponse(Long userId, String email, Role role, boolean you) {

    static MemberResponse from(Membership m, Long currentUserId) {
        return new MemberResponse(m.getUser().getId(), m.getUser().getEmail(), m.getRole(),
            m.getUser().getId().equals(currentUserId));
    }
}
