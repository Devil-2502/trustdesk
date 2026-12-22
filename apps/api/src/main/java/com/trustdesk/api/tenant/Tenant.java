package com.trustdesk.api.tenant;

import java.time.Instant;
import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Một công ty dùng TrustDesk. Mọi dữ liệu nghiệp vụ đều thuộc về một tenant. */
@Entity
@Table(name = "tenants")
public class Tenant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** REGULAR, TEMPLATE hoặc DEMO. Do database gán (mặc định REGULAR); tenant demo được tạo bằng SQL. */
    @Column(name = "kind", insertable = false, updatable = false)
    private String kind;

    /** Chỉ tenant demo có hạn: sau thời điểm này job dọn dẹp ban đêm xoá nó. */
    @Column(name = "expires_at", insertable = false, updatable = false)
    private Instant expiresAt;

    protected Tenant() {
        // JPA cần constructor không tham số
    }

    public Tenant(String name) {
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void rename(String newName) {
        this.name = newName;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public boolean isDemo() {
        return "DEMO".equals(kind);
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
