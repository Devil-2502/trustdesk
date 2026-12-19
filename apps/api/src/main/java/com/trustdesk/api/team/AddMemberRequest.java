package com.trustdesk.api.team;

import com.trustdesk.api.user.Role;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param password mật khẩu ban đầu, chỉ dùng khi email chưa có tài khoản. Email đã có tài khoản thì
 *                 bỏ qua, không bao giờ đổi mật khẩu của người khác.
 */
public record AddMemberRequest(@NotBlank @Email @Size(max = 320) String email, @NotNull Role role,
                               @Size(min = 8, max = 72) String password) {
}
