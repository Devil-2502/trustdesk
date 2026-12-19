package com.trustdesk.api.claims;

import java.time.LocalDate;

/** @param valid true nếu có chứng nhận và còn hạn tính tới hôm nay */
public record ClaimResponse(Framework framework, String name, boolean held, LocalDate validUntil, String evidence,
                            boolean valid) {

    static ClaimResponse from(Claim c, LocalDate today) {
        return new ClaimResponse(c.getFramework(), c.getFramework().displayName(), c.isHeld(), c.getValidUntil(),
            c.getEvidence(), c.isValidOn(today));
    }
}
