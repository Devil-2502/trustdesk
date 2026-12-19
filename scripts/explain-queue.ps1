# So sánh kế hoạch truy vấn của hàng đợi review khi KHÔNG và CÓ index mới (V7).
# Cần stack đang chạy và đã có dữ liệu (vài bảng hỏi). Chạy:
#   powershell -ExecutionPolicy Bypass -File .\scripts\explain-queue.ps1

$sql = @"
SET @t = (SELECT tenant_id FROM questions GROUP BY tenant_id ORDER BY COUNT(*) DESC LIMIT 1);
SET @u = (SELECT user_id FROM memberships WHERE tenant_id = @t ORDER BY id LIMIT 1);
SELECT @t AS tenant, (SELECT COUNT(*) FROM questions WHERE tenant_id = @t) AS questions_of_tenant,
       (SELECT COUNT(*) FROM questions) AS questions_total;

SELECT '1a. Queue by status - WITHOUT new index' AS plan;
EXPLAIN SELECT id FROM questions IGNORE INDEX (idx_questions_queue_status)
WHERE tenant_id = @t AND status IN ('DRAFT', 'NEEDS_REVIEW')
ORDER BY questionnaire_id DESC, row_index LIMIT 50;

SELECT '1b. Queue by status - WITH idx_questions_queue_status' AS plan;
EXPLAIN SELECT id FROM questions
WHERE tenant_id = @t AND status IN ('DRAFT', 'NEEDS_REVIEW')
ORDER BY questionnaire_id DESC, row_index LIMIT 50;

-- Nếu có assignee: chọn người đang được giao nhiều câu nhất, để kết quả có ý nghĩa
SET @u = COALESCE((SELECT assignee_id FROM questions WHERE tenant_id = @t AND assignee_id IS NOT NULL
                   GROUP BY assignee_id ORDER BY COUNT(*) DESC LIMIT 1), @u);
SELECT @u AS assignee, (SELECT COUNT(*) FROM questions WHERE tenant_id = @t AND assignee_id = @u) AS assigned;

SELECT '2a. My questions - WITHOUT new index' AS plan;
EXPLAIN SELECT id FROM questions IGNORE INDEX (idx_questions_queue_assignee)
WHERE tenant_id = @t AND assignee_id = @u AND status IN ('EMPTY', 'DRAFT', 'NEEDS_REVIEW')
ORDER BY questionnaire_id DESC, row_index LIMIT 50;

SELECT '2b. My questions - WITH idx_questions_queue_assignee (assignee_id, status)' AS plan;
EXPLAIN SELECT id FROM questions
WHERE tenant_id = @t AND assignee_id = @u AND status IN ('EMPTY', 'DRAFT', 'NEEDS_REVIEW')
ORDER BY questionnaire_id DESC, row_index LIMIT 50;
"@

# Mật khẩu lấy từ biến môi trường bên trong container MySQL, không in ra màn hình
$sql | docker compose exec -T mysql sh -c 'mysql -t -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" 2>/dev/null'
