-- V5: lưu câu trả lời do AI soạn kèm trích dẫn, và bảng "claims" cho câu hỏi về chứng nhận.

ALTER TABLE questions
    ADD COLUMN answer_type VARCHAR(30)  NULL AFTER answer,
    ADD COLUMN confidence  VARCHAR(10)  NULL AFTER answer_type,
    ADD COLUMN answered_by VARCHAR(10)  NULL AFTER confidence,
    ADD COLUMN answered_at TIMESTAMP    NULL AFTER answered_by,
    -- Lý do cần người xem lại, mỗi dòng một lý do
    ADD COLUMN warnings    TEXT         NULL AFTER answered_at,
    ADD CONSTRAINT chk_questions_answered_by CHECK (answered_by IS NULL OR answered_by IN ('AI', 'HUMAN'));

-- Bản chụp trích dẫn tại thời điểm trả lời: tài liệu nguồn bị xoá thì trích dẫn vẫn còn để đối chiếu
CREATE TABLE answer_citations (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id      BIGINT       NOT NULL,
    question_id    BIGINT       NOT NULL,
    position       INT          NOT NULL,
    chunk_id       BIGINT       NULL,
    document_title VARCHAR(255) NOT NULL,
    heading        VARCHAR(500) NOT NULL DEFAULT '',
    quote          TEXT         NOT NULL,
    page_start     INT          NULL,
    page_end       INT          NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_citations_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT fk_citations_question
        FOREIGN KEY (question_id) REFERENCES questions (id) ON DELETE CASCADE,
    CONSTRAINT fk_citations_chunk
        FOREIGN KEY (chunk_id) REFERENCES document_chunks (id) ON DELETE SET NULL,
    INDEX idx_citations_tenant_question (tenant_id, question_id, position)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Sự thật về chứng nhận do người dùng khai, có ngày hết hạn. AI không được trả lời "Yes" cho câu hỏi
-- về chứng nhận nếu ở đây không có bản ghi còn hạn.
CREATE TABLE claims (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id   BIGINT       NOT NULL,
    framework   VARCHAR(20)  NOT NULL,
    held        BOOLEAN      NOT NULL,
    valid_until DATE         NULL,
    evidence    VARCHAR(500) NULL,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_claims_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT chk_claims_framework CHECK (framework IN ('SOC2', 'ISO27001', 'PCI_DSS')),
    UNIQUE KEY uk_claims_tenant_framework (tenant_id, framework)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
