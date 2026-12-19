-- V6: kho câu trả lời đã duyệt (dùng lại thay vì gọi LLM), đếm lượt gọi LLM, và khoá lạc quan cho câu hỏi.

-- Mỗi lần sửa câu hỏi, version tăng 1. Hai người sửa cùng lúc thì người lưu sau nhận 409 thay vì ghi đè.
ALTER TABLE questions ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Thêm nguồn trả lời LIBRARY (lấy từ kho đã duyệt)
ALTER TABLE questions DROP CHECK chk_questions_answered_by;
ALTER TABLE questions ADD CONSTRAINT chk_questions_answered_by
    CHECK (answered_by IS NULL OR answered_by IN ('AI', 'HUMAN', 'LIBRARY'));

CREATE TABLE approved_answers (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    tenant_id          BIGINT      NOT NULL,
    -- SHA-256 (hex) của câu hỏi đã chuẩn hoá: bỏ số thứ tự, chữ thường, gộp khoảng trắng, bỏ dấu câu cuối
    question_hash      VARCHAR(64) NOT NULL,
    question_text      TEXT        NOT NULL,
    answer             TEXT        NOT NULL,
    answer_type        VARCHAR(30) NULL,
    -- Bản chụp trích dẫn lúc duyệt, dạng JSON
    citations_json     TEXT        NULL,
    source_question_id BIGINT      NULL,
    approved_at        TIMESTAMP   NOT NULL,
    times_reused       INT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT fk_approved_answers_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT fk_approved_answers_question
        FOREIGN KEY (source_question_id) REFERENCES questions (id) ON DELETE SET NULL,
    -- Tra cứu theo (tenant, hash) là truy vấn nóng nhất của kho: dùng chính unique index này
    UNIQUE KEY uk_approved_answers_tenant_hash (tenant_id, question_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Mỗi câu trả lời được soạn: từ LLM (có token) hoặc lấy từ kho (không tốn token)
CREATE TABLE answer_usage (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id        BIGINT       NOT NULL,
    questionnaire_id BIGINT       NULL,
    question_id      BIGINT       NULL,
    source           VARCHAR(10)  NOT NULL,
    model            VARCHAR(100) NULL,
    prompt_tokens    INT          NULL,
    output_tokens    INT          NULL,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_answer_usage_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT fk_answer_usage_questionnaire
        FOREIGN KEY (questionnaire_id) REFERENCES questionnaires (id) ON DELETE SET NULL,
    CONSTRAINT chk_answer_usage_source CHECK (source IN ('LLM', 'LIBRARY')),
    INDEX idx_answer_usage_tenant_questionnaire (tenant_id, questionnaire_id, source)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
