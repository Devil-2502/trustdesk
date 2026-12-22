-- V9: soạn cả bảng hỏi bằng job chạy nền.
--
-- Mỗi job có một dòng cho mỗi câu hỏi cần soạn. Worker lấy từng dòng bằng SELECT ... FOR UPDATE SKIP LOCKED,
-- nên nhiều worker (nhiều thread hoặc nhiều container) chạy song song mà không bao giờ soạn trùng một câu.

CREATE TABLE draft_jobs (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    tenant_id        BIGINT      NOT NULL,
    questionnaire_id BIGINT      NOT NULL,
    created_by       BIGINT      NOT NULL,
    -- RUNNING -> DONE (hết việc) hoặc CANCELLED (người dùng dừng)
    status           VARCHAR(20) NOT NULL,
    total            INT         NOT NULL DEFAULT 0,
    created_at       TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    finished_at      TIMESTAMP(3) NULL,
    -- Mỗi bảng hỏi chỉ có tối đa một job đang chạy, do database bảo đảm: active = 1 khi đang chạy, NULL khi
    -- đã xong; UNIQUE (questionnaire_id, active) bỏ qua các dòng có NULL. Bấm "Soạn tất cả" hai lần (hoặc hai
    -- người bấm cùng lúc) nhận lại cùng một job thay vì tạo job thứ hai.
    -- (Không dùng generated column theo status được: MySQL cấm ON DELETE CASCADE trên cột gốc của nó.)
    active           TINYINT     NULL DEFAULT 1,
    PRIMARY KEY (id),
    CONSTRAINT fk_draft_jobs_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_jobs_questionnaire
        FOREIGN KEY (questionnaire_id) REFERENCES questionnaires (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_jobs_user
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT chk_draft_jobs_status CHECK (status IN ('RUNNING', 'DONE', 'CANCELLED')),
    -- active luôn khớp với status, kể cả khi ai đó sửa tay trong database
    CONSTRAINT chk_draft_jobs_active
        CHECK ((status = 'RUNNING' AND active = 1) OR (status <> 'RUNNING' AND active IS NULL)),
    UNIQUE KEY uk_draft_jobs_active (questionnaire_id, active),
    INDEX idx_draft_jobs_tenant_questionnaire (tenant_id, questionnaire_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE draft_job_items (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id    BIGINT       NOT NULL,
    job_id       BIGINT       NOT NULL,
    question_id  BIGINT       NOT NULL,
    -- PENDING -> RUNNING -> DONE | SKIPPED | FAILED; PENDING -> CANCELLED khi job bị dừng.
    -- Lỗi tạm thời (429, LLM quá tải): RUNNING -> PENDING với available_at lùi lại (backoff).
    status       VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    attempts     INT          NOT NULL DEFAULT 0,
    available_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    -- Worker giữ dòng bằng một "lease": hết hạn mà chưa xong (container bị kill) thì dòng được trả về PENDING.
    -- Kết quả chỉ được lưu nếu lease_token còn khớp, nên một dòng không bao giờ được ghi hai lần.
    lease_token  CHAR(36)     NULL,
    lease_until  TIMESTAMP(3) NULL,
    -- LLM, LIBRARY (lấy từ kho đã duyệt) hoặc NONE (kho kiến thức không có gì liên quan)
    outcome      VARCHAR(10)  NULL,
    last_error   VARCHAR(500) NULL,
    updated_at   TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT fk_draft_job_items_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_job_items_job
        FOREIGN KEY (job_id) REFERENCES draft_jobs (id) ON DELETE CASCADE,
    -- Chọn lại cột (xoá câu hỏi) thì dòng của job cũng mất theo
    CONSTRAINT fk_draft_job_items_question
        FOREIGN KEY (question_id) REFERENCES questions (id) ON DELETE CASCADE,
    CONSTRAINT chk_draft_job_items_status
        CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'SKIPPED', 'FAILED', 'CANCELLED')),
    -- Idempotency: một câu hỏi xuất hiện đúng một lần trong một job
    UNIQUE KEY uk_draft_job_items_job_question (job_id, question_id),
    -- Truy vấn lấy việc của worker: WHERE status = 'PENDING' AND available_at <= NOW(3) ORDER BY available_at, id
    INDEX idx_draft_job_items_claim (status, available_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
