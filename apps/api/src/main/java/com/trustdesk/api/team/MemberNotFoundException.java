package com.trustdesk.api.team;

import com.trustdesk.api.common.NotFoundException;

public class MemberNotFoundException extends NotFoundException {

    public MemberNotFoundException(Long userId) {
        super("Member " + userId + " not found");
    }
}
