package com.trustdesk.api.demo;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

/** Vài câu INSERT dùng chung, trả về id vừa tạo. */
final class DemoSql {

    private DemoSql() {
    }

    static long insertTenant(JdbcTemplate jdbc, String name, String kind, Instant expiresAt) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO tenants (name, kind, expires_at) VALUES (?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setString(2, kind);
            ps.setTimestamp(3, expiresAt == null ? null : Timestamp.from(expiresAt));
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    static long insertUser(JdbcTemplate jdbc, String email, String passwordHash) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO users (email, password_hash) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, email);
            ps.setString(2, passwordHash);
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    /** INSERT ... SELECT một dòng và trả về id mới (dùng cho documents, questionnaires). */
    static long insertReturningId(JdbcTemplate jdbc, String sql, Object... args) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }
}
