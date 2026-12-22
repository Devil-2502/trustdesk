-- V10: demo mode. Mỗi khách bấm "Thử demo" nhận một tenant riêng, sao chép từ một tenant mẫu đã nạp sẵn dữ liệu,
-- và tự bị xoá sau 24 giờ. Khách này không thấy, không sửa được dữ liệu của khách khác.

ALTER TABLE tenants
    -- REGULAR: công ty thật; TEMPLATE: tenant mẫu để sao chép; DEMO: bản sao của một khách dùng thử
    ADD COLUMN kind       VARCHAR(10) NOT NULL DEFAULT 'REGULAR',
    -- Chỉ tenant DEMO có hạn; job dọn dẹp ban đêm xoá các tenant đã hết hạn (dữ liệu xoá theo ON DELETE CASCADE)
    ADD COLUMN expires_at TIMESTAMP   NULL,
    ADD CONSTRAINT chk_tenants_kind CHECK (kind IN ('REGULAR', 'TEMPLATE', 'DEMO')),
    ADD INDEX idx_tenants_kind_expires (kind, expires_at);

-- Trạng thái tenant mẫu: đang nạp hay đã sẵn sàng. Một dòng duy nhất (id = 1).
CREATE TABLE demo_template (
    id           TINYINT     NOT NULL,
    tenant_id    BIGINT      NULL,
    -- SEEDING: đang nạp; READY: dùng được; FAILED: lỗi (ví dụ chưa có GEMINI_API_KEY), sẽ thử lại sau
    status       VARCHAR(10) NOT NULL,
    seed_version INT         NOT NULL,
    message      VARCHAR(500) NULL,
    updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_demo_template_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE SET NULL,
    CONSTRAINT chk_demo_template_status CHECK (status IN ('SEEDING', 'READY', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
