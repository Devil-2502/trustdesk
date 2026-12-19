-- V1: nền tảng multi-tenancy
-- Một tenant là một công ty dùng TrustDesk. Một user có thể thuộc nhiều tenant,
-- mỗi tenant với một role riêng, thông qua bảng memberships.

CREATE TABLE tenants (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    name        VARCHAR(255) NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE users (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    email          VARCHAR(320) NOT NULL,  -- 320 = độ dài tối đa của email theo chuẩn
    password_hash  VARCHAR(100) NOT NULL,  -- BCrypt 60 ký tự, chừa chỗ cho prefix {bcrypt}
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uq_users_email UNIQUE (email)  -- collation _ci: A@x.com và a@x.com bị coi là trùng
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE memberships (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_id     BIGINT      NOT NULL,
    tenant_id   BIGINT      NOT NULL,
    role        VARCHAR(20) NOT NULL,
    created_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uq_memberships_user_tenant UNIQUE (user_id, tenant_id),
    CONSTRAINT fk_memberships_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_memberships_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT chk_memberships_role
        CHECK (role IN ('OWNER', 'ANSWERER', 'REVIEWER', 'VIEWER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Liệt kê thành viên của một tenant (UNIQUE ở trên đã phục vụ truy vấn theo user_id)
CREATE INDEX idx_memberships_tenant ON memberships (tenant_id);
