package com.trustdesk.api.jobs;

import java.time.Instant;

/**
 * Tiến độ của một job soạn nháp, gửi cho UI qua REST và SSE.
 *
 * @param pending     chưa tới lượt, hoặc đang chờ thử lại sau lỗi tạm thời
 * @param skipped     câu đã được duyệt hoặc đã có người trả lời trong lúc job chạy
 * @param llmCalls    số câu AI soạn (tốn lượt gọi LLM)
 * @param libraryHits số câu lấy từ kho đã duyệt (không tốn lượt gọi)
 * @param lastError   lỗi gần nhất, kể cả lỗi tạm thời đang chờ thử lại
 */
public record JobSnapshot(long id, long questionnaireId, String status, int total, int pending, int running,
                          int done, int skipped, int failed, int cancelled, int llmCalls, int libraryHits,
                          String lastError, Instant createdAt, Instant finishedAt) {

    public boolean finished() {
        return !DraftJobStore.JOB_RUNNING.equals(status);
    }

    /** Số câu đã xử lý xong, theo bất kỳ cách nào. */
    public int processed() {
        return done + skipped + failed + cancelled;
    }
}
