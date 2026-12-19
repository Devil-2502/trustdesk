-- V2: bảng đầu tiên thuộc về tenant.
-- Mọi bảng nghiệp vụ từ đây đều có tenant_id và được lọc tự động theo tenant đang đăng nhập.
-- Tuần 2 sẽ thêm cột cho file Excel gốc, sheet, cột câu hỏi/câu trả lời...

CREATE TABLE questionnaires (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id   BIGINT       NOT NULL,
    name        VARCHAR(255) NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_questionnaires_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    -- Mọi truy vấn đều có "WHERE tenant_id = ?", nên tenant_id đứng đầu index
    INDEX idx_questionnaires_tenant (tenant_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
