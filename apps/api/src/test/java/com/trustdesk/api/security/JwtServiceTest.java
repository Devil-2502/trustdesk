package com.trustdesk.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.trustdesk.api.user.Role;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;

class JwtServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final AuthPrincipal PRINCIPAL = new AuthPrincipal(1L, 42L, Role.REVIEWER);

    private final JwtService service = new JwtService(SECRET, Duration.ofHours(1), Clock.systemUTC());

    @Test
    void issuedTokenParsesBackToSamePrincipal() {
        String token = service.issue(PRINCIPAL);

        assertThat(service.parse(token)).isEqualTo(PRINCIPAL);
    }

    @Test
    void rejectsTokenSignedWithAnotherKey() {
        JwtService attacker = new JwtService("ffffffffffffffffffffffffffffffff", Duration.ofHours(1), Clock.systemUTC());
        String forged = attacker.issue(PRINCIPAL);

        assertThatThrownBy(() -> service.parse(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredToken() {
        Clock twoHoursAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC);
        JwtService past = new JwtService(SECRET, Duration.ofHours(1), twoHoursAgo);
        String expired = past.issue(PRINCIPAL);

        assertThatThrownBy(() -> service.parse(expired)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> service.parse("abc.def.ghi")).isInstanceOf(JwtException.class);
    }

    @Test
    void refusesSecretShorterThan256Bits() {
        assertThatThrownBy(() -> new JwtService("too-short", Duration.ofHours(1), Clock.systemUTC()))
            .isInstanceOf(IllegalStateException.class);
    }
}
