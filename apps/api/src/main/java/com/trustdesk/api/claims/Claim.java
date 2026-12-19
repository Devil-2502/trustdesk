package com.trustdesk.api.claims;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.hibernate.annotations.Filter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Sự thật về một chứng nhận, do người có thẩm quyền trong công ty khai:
 * có hay không, còn hạn tới ngày nào, bằng chứng ở đâu.
 */
@Entity
@Table(name = "claims")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class Claim extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20, updatable = false)
    private Framework framework;

    @Column(nullable = false)
    private boolean held;

    @Column(name = "valid_until")
    private LocalDate validUntil;

    @Column(length = 500)
    private String evidence;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Claim() {
    }

    public Claim(Framework framework, boolean held, LocalDate validUntil, String evidence) {
        this.framework = framework;
        update(held, validUntil, evidence);
    }

    public void update(boolean held, LocalDate validUntil, String evidence) {
        this.held = held;
        this.validUntil = validUntil;
        this.evidence = evidence == null || evidence.isBlank() ? null : evidence.trim();
    }

    /** Có chứng nhận, có ngày hết hạn, và chưa hết hạn vào ngày today. */
    public boolean isValidOn(LocalDate today) {
        return held && validUntil != null && !validUntil.isBefore(today);
    }

    public Long getId() {
        return id;
    }

    public Framework getFramework() {
        return framework;
    }

    public boolean isHeld() {
        return held;
    }

    public LocalDate getValidUntil() {
        return validUntil;
    }

    public String getEvidence() {
        return evidence;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
