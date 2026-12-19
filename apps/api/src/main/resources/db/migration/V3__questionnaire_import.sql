-- V3: import bảng hỏi từ file Excel.

-- Thông tin file gốc và cách đọc file (sheet nào, cột nào, bắt đầu từ dòng nào)
ALTER TABLE questionnaires
    ADD COLUMN status            VARCHAR(20)  NOT NULL DEFAULT 'NEW' AFTER name,
    ADD COLUMN original_filename VARCHAR(255) NULL,
    ADD COLUMN storage_key       VARCHAR(255) NULL,
    ADD COLUMN sheet_name        VARCHAR(100) NULL,
    ADD COLUMN question_column   VARCHAR(3)   NULL,
    ADD COLUMN answer_column     VARCHAR(3)   NULL,
    ADD COLUMN start_row         INT          NULL,
    ADD CONSTRAINT chk_questionnaires_status CHECK (status IN ('NEW', 'UPLOADED', 'MAPPED'));

-- Mỗi câu hỏi nhớ vị trí dòng trong file gốc, để lúc export ghi câu trả lời đúng ô
CREATE TABLE questions (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id        BIGINT       NOT NULL,
    questionnaire_id BIGINT       NOT NULL,
    sheet_name       VARCHAR(100) NOT NULL,
    row_index        INT          NOT NULL,  -- tính từ 0 như Apache POI; dòng Excel = row_index + 1
    text             TEXT         NOT NULL,
    answer           TEXT         NULL,
    status           VARCHAR(20)  NOT NULL DEFAULT 'EMPTY',
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_questions_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT fk_questions_questionnaire
        FOREIGN KEY (questionnaire_id) REFERENCES questionnaires (id) ON DELETE CASCADE,
    -- Một dòng Excel chỉ ứng với một câu hỏi: import lại không bị nhân đôi
    CONSTRAINT uq_questions_position UNIQUE (questionnaire_id, sheet_name, row_index),
    CONSTRAINT chk_questions_status CHECK (status IN ('EMPTY', 'DRAFT', 'NEEDS_REVIEW', 'APPROVED')),
    INDEX idx_questions_tenant_questionnaire (tenant_id, questionnaire_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
