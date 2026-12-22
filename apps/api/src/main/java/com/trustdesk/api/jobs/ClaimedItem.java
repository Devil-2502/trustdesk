package com.trustdesk.api.jobs;

/** Một câu hỏi worker vừa nhận; leaseToken chứng minh worker này còn giữ nó khi lưu kết quả. */
record ClaimedItem(long id, long tenantId, long jobId, long questionnaireId, long questionId, long createdBy,
                   int attempts, String leaseToken) {
}
