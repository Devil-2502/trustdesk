package com.trustdesk.api.jobs;

/**
 * Worker giữ câu hỏi quá lâu (lease hết hạn) và một worker khác đã nhận lại nó.
 * Ném ra trong transaction lưu kết quả để huỷ cả câu trả lời: chỉ một worker được ghi.
 */
class LeaseLostException extends RuntimeException {

    LeaseLostException(long itemId) {
        super("Lease on draft job item " + itemId + " was lost");
    }
}
