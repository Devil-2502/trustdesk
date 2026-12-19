package com.trustdesk.api.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.trustdesk.api.user.Role;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;

/** Tạo và kiểm tra JWT ký bằng HMAC-SHA256. */
@Service
public class JwtService {

    private static final String CLAIM_TENANT = "tid";
    private static final String CLAIM_ROLE = "role";
    private static final int MIN_SECRET_BYTES = 32; // HS256 cần khóa tối thiểu 256 bit

    private final SecretKey key;
    private final Duration ttl;
    private final Clock clock;

    @Autowired
    public JwtService(@Value("${trustdesk.jwt.secret}") String secret,
                      @Value("${trustdesk.jwt.ttl:PT1H}") Duration ttl) {
        this(secret, ttl, Clock.systemUTC());
    }

    /** Dùng trong test để điều khiển thời gian. */
    JwtService(String secret, Duration ttl, Clock clock) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must be at least " + MIN_SECRET_BYTES + " bytes");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.ttl = ttl;
        this.clock = clock;
    }

    public String issue(AuthPrincipal principal) {
        Instant now = clock.instant();
        return Jwts.builder()
            .subject(String.valueOf(principal.userId()))
            .claim(CLAIM_TENANT, principal.tenantId())
            .claim(CLAIM_ROLE, principal.role().name())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(ttl)))
            .signWith(key)
            .compact();
    }

    /**
     * Kiểm tra chữ ký và hạn dùng rồi trả về principal.
     *
     * @throws io.jsonwebtoken.JwtException nếu token sai chữ ký, hết hạn hoặc thiếu claim
     */
    public AuthPrincipal parse(String token) {
        Claims claims = Jwts.parser()
            .verifyWith(key)
            .clock(() -> Date.from(clock.instant()))
            .build()
            .parseSignedClaims(token)
            .getPayload();

        Object tenant = claims.get(CLAIM_TENANT);
        Object role = claims.get(CLAIM_ROLE);
        if (claims.getSubject() == null || !(tenant instanceof Number) || !(role instanceof String)) {
            throw new MalformedJwtException("Token is missing required claims");
        }
        try {
            return new AuthPrincipal(
                Long.valueOf(claims.getSubject()),
                ((Number) tenant).longValue(),
                Role.valueOf((String) role));
        } catch (IllegalArgumentException e) {
            throw new MalformedJwtException("Token has invalid claims", e);
        }
    }

    public Duration ttl() {
        return ttl;
    }
}
