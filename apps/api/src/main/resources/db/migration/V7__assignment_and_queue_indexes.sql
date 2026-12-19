-- V7: giao câu hỏi cho thành viên, và 2 index cho hàng đợi review.

ALTER TABLE questions
    ADD COLUMN assignee_id BIGINT NULL AFTER status,
    ADD CONSTRAINT fk_questions_assignee
        FOREIGN KEY (assignee_id) REFERENCES users (id) ON DELETE SET NULL;

-- "Câu được giao cho tôi, đang chờ xử lý": WHERE tenant_id = ? AND assignee_id = ? AND status IN (...)
CREATE INDEX idx_questions_queue_assignee ON questions (tenant_id, assignee_id, status);

-- "Mọi câu cần xem lại": WHERE tenant_id = ? AND status IN (...) ORDER BY questionnaire_id DESC, row_index.
-- MySQL nhảy thẳng tới các dòng có đúng tenant + status thay vì đọc hết câu hỏi của tenant.
-- (Với status IN nhiều giá trị, MySQL vẫn phải sắp xếp, nhưng chỉ trên tập dòng đã lọc.)
CREATE INDEX idx_questions_queue_status ON questions (tenant_id, status, questionnaire_id, row_index);
