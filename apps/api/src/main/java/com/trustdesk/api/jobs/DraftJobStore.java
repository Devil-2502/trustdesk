package com.trustdesk.api.jobs;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/**
 * Toàn bộ SQL của job soạn nháp. Viết tay bằng JDBC vì phần quan trọng là khoá dòng
 * (FOR UPDATE SKIP LOCKED, FOR SHARE), thứ mà JPA không diễn đạt rõ được.
 *
 * Quy tắc tenant: mọi truy vấn phục vụ người dùng đều có "tenant_id = ?". Riêng {@link #claimNext} và
 * {@link #reclaimExpired} cố ý chạy trên mọi tenant: worker là tiến trình hệ thống, nhận việc của ai thì
 * chạy với đúng tenant và người tạo job đó.
 *
 * Thứ tự khoá để không deadlock: dòng job trước, rồi các dòng item. Transaction nhận việc chỉ khoá item
 * và không bao giờ chờ khoá job.
 *
 * Mọi method phải được gọi trong transaction (TransactionTemplate ở service/worker).
 */
@Repository
public class DraftJobStore {

    static final String JOB_RUNNING = "RUNNING";
    static final String JOB_DONE = "DONE";
    static final String JOB_CANCELLED = "CANCELLED";

    static final String ITEM_PENDING = "PENDING";
    static final String ITEM_RUNNING = "RUNNING";
    static final String ITEM_DONE = "DONE";
    static final String ITEM_SKIPPED = "SKIPPED";
    static final String ITEM_FAILED = "FAILED";
    static final String ITEM_CANCELLED = "CANCELLED";

    private static final int MAX_ERROR_LENGTH = 500;

    private final JdbcTemplate jdbc;

    public DraftJobStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- Tạo job ------------------------------------------------------------------------------------------

    /** @throws org.springframework.dao.DataIntegrityViolationException nếu bảng hỏi đã có job đang chạy */
    long insertJob(long tenantId, long questionnaireId, long userId) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO draft_jobs (tenant_id, questionnaire_id, created_by, status) VALUES (?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, tenantId);
            ps.setLong(2, questionnaireId);
            ps.setLong(3, userId);
            ps.setString(4, JOB_RUNNING);
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    /** Một dòng cho mỗi câu chưa có câu trả lời và chưa được duyệt, theo thứ tự trong file Excel. */
    int insertItems(long tenantId, long jobId, long questionnaireId) {
        int count = jdbc.update("""
            INSERT INTO draft_job_items (tenant_id, job_id, question_id)
            SELECT q.tenant_id, ?, q.id
            FROM questions q
            WHERE q.tenant_id = ? AND q.questionnaire_id = ?
              AND q.status <> 'APPROVED'
              AND (q.answer IS NULL OR TRIM(q.answer) = '')
            ORDER BY q.row_index
            """, jobId, tenantId, questionnaireId);
        jdbc.update("UPDATE draft_jobs SET total = ? WHERE id = ? AND tenant_id = ?", count, jobId, tenantId);
        if (count == 0) {
            jdbc.update("UPDATE draft_jobs SET status = ?, active = NULL, finished_at = NOW(3) WHERE id = ?", JOB_DONE, jobId);
        }
        return count;
    }

    Optional<Long> activeJobId(long tenantId, long questionnaireId) {
        return first(jdbc.queryForList(
            "SELECT id FROM draft_jobs WHERE tenant_id = ? AND questionnaire_id = ? AND status = ?",
            Long.class, tenantId, questionnaireId, JOB_RUNNING));
    }

    Optional<Long> latestJobId(long tenantId, long questionnaireId) {
        return first(jdbc.queryForList(
            "SELECT id FROM draft_jobs WHERE tenant_id = ? AND questionnaire_id = ? ORDER BY id DESC LIMIT 1",
            Long.class, tenantId, questionnaireId));
    }

    // ---- Worker ---------------------------------------------------------------------------------------------

    /**
     * Nhận câu tiếp theo đến lượt, của bất kỳ tenant nào.
     *
     * SKIP LOCKED: dòng đang bị worker khác khoá thì bỏ qua và lấy dòng sau, thay vì đứng chờ.
     * Nhiều worker cùng chạy câu lệnh này sẽ nhận các câu khác nhau.
     */
    Optional<ClaimedItem> claimNext(Duration lease) {
        List<long[]> rows = jdbc.query("""
            SELECT id, attempts FROM draft_job_items
            WHERE status = 'PENDING' AND available_at <= NOW(3)
            ORDER BY available_at, id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, (rs, i) -> new long[] {rs.getLong("id"), rs.getInt("attempts")});
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        long itemId = rows.get(0)[0];
        String token = UUID.randomUUID().toString();
        jdbc.update("""
            UPDATE draft_job_items
            SET status = 'RUNNING', attempts = attempts + 1, lease_token = ?,
                lease_until = DATE_ADD(NOW(3), INTERVAL ? MICROSECOND)
            WHERE id = ?
            """, token, lease.toNanos() / 1000, itemId);
        return Optional.of(jdbc.queryForObject("""
            SELECT i.id, i.tenant_id, i.job_id, j.questionnaire_id, i.question_id, j.created_by, i.attempts
            FROM draft_job_items i JOIN draft_jobs j ON j.id = i.job_id
            WHERE i.id = ?
            """, (rs, i) -> new ClaimedItem(rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("job_id"),
                rs.getLong("questionnaire_id"), rs.getLong("question_id"), rs.getLong("created_by"),
                rs.getInt("attempts"), token), itemId));
    }

    /** Worker chết giữa chừng (container bị kill): hết lease thì trả câu về hàng đợi. */
    int reclaimExpired() {
        return jdbc.update("""
            UPDATE draft_job_items
            SET status = 'PENDING', lease_token = NULL, lease_until = NULL
            WHERE status = 'RUNNING' AND lease_until < NOW(3)
            """);
    }

    /** Khoá dòng job; mọi thay đổi trạng thái item của job đó đi sau bước này. */
    Optional<String> lockJob(long jobId) {
        return first(jdbc.queryForList("SELECT status FROM draft_jobs WHERE id = ? FOR UPDATE", String.class, jobId));
    }

    /** @return false nếu worker không còn giữ dòng này (lease đã bị nhận lại) */
    boolean finishItem(ClaimedItem item, String status, String outcome, String error) {
        return jdbc.update("""
            UPDATE draft_job_items
            SET status = ?, outcome = ?, last_error = ?, lease_token = NULL, lease_until = NULL
            WHERE id = ? AND status = 'RUNNING' AND lease_token = ?
            """, status, outcome, truncate(error), item.id(), item.leaseToken()) == 1;
    }

    /** Lỗi tạm thời: trả về hàng đợi, chỉ đến lượt lại sau {@code delay}. */
    boolean retryLater(ClaimedItem item, Duration delay, String error) {
        return jdbc.update("""
            UPDATE draft_job_items
            SET status = 'PENDING', available_at = DATE_ADD(NOW(3), INTERVAL ? MICROSECOND),
                last_error = ?, lease_token = NULL, lease_until = NULL
            WHERE id = ? AND status = 'RUNNING' AND lease_token = ?
            """, delay.toNanos() / 1000, truncate(error), item.id(), item.leaseToken()) == 1;
    }

    /**
     * Đóng job khi không còn câu nào đang chờ hoặc đang chạy. Gọi sau {@link #lockJob}.
     *
     * Đếm bằng FOR SHARE (đọc bản mới nhất đã commit) chứ không đọc theo snapshot của transaction:
     * hai worker xong hai câu cuối cùng lúc vẫn có đúng một người đóng job.
     */
    void completeIfFinished(long jobId) {
        Integer open = jdbc.queryForObject("""
            SELECT COUNT(*) FROM draft_job_items
            WHERE job_id = ? AND status IN ('PENDING', 'RUNNING')
            FOR SHARE
            """, Integer.class, jobId);
        if (open != null && open == 0) {
            jdbc.update("UPDATE draft_jobs SET status = ?, active = NULL, finished_at = NOW(3) WHERE id = ? AND status = ?",
                JOB_DONE, jobId, JOB_RUNNING);
        }
    }

    // ---- Người dùng -----------------------------------------------------------------------------------------

    /** Dừng job: các câu chưa tới lượt bị huỷ; câu đang soạn dở vẫn được lưu khi xong. */
    boolean cancel(long tenantId, long jobId) {
        Optional<String> status = first(jdbc.queryForList(
            "SELECT status FROM draft_jobs WHERE id = ? AND tenant_id = ? FOR UPDATE", String.class, jobId, tenantId));
        if (status.isEmpty()) {
            return false;
        }
        if (JOB_RUNNING.equals(status.get())) {
            jdbc.update("UPDATE draft_jobs SET status = ?, active = NULL, finished_at = NOW(3) WHERE id = ?", JOB_CANCELLED, jobId);
            jdbc.update("UPDATE draft_job_items SET status = ? WHERE job_id = ? AND status = ?",
                ITEM_CANCELLED, jobId, ITEM_PENDING);
        }
        return true;
    }

    Optional<JobSnapshot> snapshot(long tenantId, long jobId) {
        List<Object[]> jobs = jdbc.query("""
            SELECT questionnaire_id, status, total, created_at, finished_at
            FROM draft_jobs WHERE id = ? AND tenant_id = ?
            """, (rs, i) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getInt(3), instant(rs, 4), instant(rs, 5)},
            jobId, tenantId);
        if (jobs.isEmpty()) {
            return Optional.empty();
        }
        Object[] job = jobs.get(0);
        int[] counts = new int[8]; // pending, running, done, skipped, failed, cancelled, llm, library
        jdbc.query("""
            SELECT status, outcome, COUNT(*) AS n FROM draft_job_items
            WHERE job_id = ? AND tenant_id = ?
            GROUP BY status, outcome
            """, (RowCallbackHandler) rs -> {
                int n = rs.getInt("n");
                switch (rs.getString("status")) {
                    case ITEM_PENDING -> counts[0] += n;
                    case ITEM_RUNNING -> counts[1] += n;
                    case ITEM_DONE -> counts[2] += n;
                    case ITEM_SKIPPED -> counts[3] += n;
                    case ITEM_FAILED -> counts[4] += n;
                    case ITEM_CANCELLED -> counts[5] += n;
                    default -> { }
                }
                String outcome = rs.getString("outcome");
                if ("LLM".equals(outcome)) {
                    counts[6] += n;
                } else if ("LIBRARY".equals(outcome)) {
                    counts[7] += n;
                }
            }, jobId, tenantId);
        String lastError = first(jdbc.queryForList("""
            SELECT last_error FROM draft_job_items
            WHERE job_id = ? AND tenant_id = ? AND last_error IS NOT NULL
            ORDER BY updated_at DESC, id DESC LIMIT 1
            """, String.class, jobId, tenantId)).orElse(null);
        return Optional.of(new JobSnapshot(jobId, (Long) job[0], (String) job[1], (Integer) job[2],
            counts[0], counts[1], counts[2], counts[3], counts[4], counts[5], counts[6], counts[7], lastError,
            (Instant) job[3], (Instant) job[4]));
    }

    private static Instant instant(ResultSet rs, int column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static String truncate(String error) {
        return error == null || error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }

    private static <T> Optional<T> first(List<T> values) {
        return values.isEmpty() ? Optional.empty() : Optional.ofNullable(values.get(0));
    }
}
