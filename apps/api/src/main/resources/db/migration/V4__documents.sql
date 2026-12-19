-- V4: kho kiến thức của mỗi tenant: tài liệu (policy, SOC 2...) và các đoạn (chunk) cắt ra từ đó.

CREATE TABLE documents (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id         BIGINT       NOT NULL,
    title             VARCHAR(255) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    format            VARCHAR(20)  NOT NULL,
    storage_key       VARCHAR(255) NOT NULL,
    chunk_count       INT          NOT NULL DEFAULT 0,
    -- NULL nghĩa là chưa có embedding (ví dụ chưa cấu hình GEMINI_API_KEY): vẫn tìm được bằng full-text
    embedding_model   VARCHAR(100) NULL,
    embedding_error   VARCHAR(500) NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_documents_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    INDEX idx_documents_tenant (tenant_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE document_chunks (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    tenant_id    BIGINT        NOT NULL,
    document_id  BIGINT        NOT NULL,
    chunk_index  INT           NOT NULL,
    heading      VARCHAR(500)  NOT NULL DEFAULT '',
    content      TEXT          NOT NULL,
    token_count  INT           NOT NULL,
    page_start   INT           NULL,
    page_end     INT           NULL,
    -- Vector float32 little-endian, đã chuẩn hoá (768 chiều = 3072 byte)
    embedding    VARBINARY(8192) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_chunks_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    -- Xoá tài liệu thì các chunk của nó tự bị xoá
    CONSTRAINT fk_chunks_document
        FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE CASCADE,
    UNIQUE KEY uk_chunks_document_index (document_id, chunk_index),
    INDEX idx_chunks_tenant_document (tenant_id, document_id),
    -- Phần "full-text" của hybrid retrieval (tuần 3)
    FULLTEXT INDEX ft_chunks_heading_content (heading, content)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
