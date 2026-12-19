-- V8: chỉnh index cho bộ lọc "câu của tôi" sau khi đo bằng EXPLAIN (xem docs/indexes.md).
--
-- V7 thêm (tenant_id, assignee_id, status), nhưng MySQL không dùng: nó chọn index mà MySQL tự tạo cho
-- khoá ngoại assignee_id, vì một user chỉ thuộc vài tenant nên assignee_id đã đủ chọn lọc.
-- Thay hai index đó bằng một: (assignee_id, status). Index này phục vụ được khoá ngoại (assignee_id đứng
-- đầu) và lọc luôn theo status. Ít hơn một index, mỗi lần ghi nhẹ hơn.
--
-- An toàn về tenant: truy vấn vẫn có "tenant_id = ?" (Hibernate filter), chỉ là không cần nằm trong index.

ALTER TABLE questions DROP FOREIGN KEY fk_questions_assignee;
ALTER TABLE questions DROP INDEX fk_questions_assignee, DROP INDEX idx_questions_queue_assignee;
ALTER TABLE questions
    ADD INDEX idx_questions_queue_assignee (assignee_id, status),
    ADD CONSTRAINT fk_questions_assignee FOREIGN KEY (assignee_id) REFERENCES users (id) ON DELETE SET NULL;
