package com.trustdesk.api.claims;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClaimService {

    private final ClaimRepository claims;
    private final Clock clock;

    public ClaimService(ClaimRepository claims, Clock clock) {
        this.claims = claims;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ClaimResponse> list() {
        LocalDate today = LocalDate.now(clock);
        return claims.findAllByOrderByFramework().stream().map(c -> ClaimResponse.from(c, today)).toList();
    }

    @Transactional
    public ClaimResponse put(Framework framework, ClaimRequest request) {
        Claim claim = claims.findVisible(framework).orElse(null);
        if (claim == null) {
            claim = claims.save(new Claim(framework, request.held(), request.validUntil(), request.evidence()));
        } else {
            claim.update(request.held(), request.validUntil(), request.evidence());
        }
        return ClaimResponse.from(claim, LocalDate.now(clock));
    }

    @Transactional
    public void delete(Framework framework) {
        claims.findVisible(framework).ifPresent(claims::delete);
    }
}
