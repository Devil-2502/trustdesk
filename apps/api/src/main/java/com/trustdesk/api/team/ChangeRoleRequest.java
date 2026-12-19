package com.trustdesk.api.team;

import com.trustdesk.api.user.Role;

import jakarta.validation.constraints.NotNull;

public record ChangeRoleRequest(@NotNull Role role) {
}
