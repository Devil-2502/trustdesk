package com.trustdesk.api.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;

/**
 * Lớp cha của mọi entity thuộc về một tenant.
 *
 * Cách dùng cho entity mới:
 *   1. extends TenantScopedEntity
 *   2. thêm @Filter(name = TenantScopedEntity.TENANT_FILTER) lên class entity
 *   3. bảng có cột tenant_id
 *
 * Khi lưu, tenant_id được gán tự động từ JWT. Không có setter, nên không thể chuyển
 * dữ liệu sang tenant khác.
 */
@MappedSuperclass
public abstract class TenantScopedEntity {

    public static final String TENANT_FILTER = "tenantFilter";
    public static final String TENANT_PARAM = "tenantId";

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    @PrePersist
    void assignTenant() {
        if (tenantId == null) {
            tenantId = TenantContext.requireTenantId();
        }
    }

    public Long getTenantId() {
        return tenantId;
    }
}
