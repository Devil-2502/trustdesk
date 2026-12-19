package com.trustdesk.api.retrieval;

import java.util.List;

/**
 * @param vectorSearch false nếu lần này chỉ tìm bằng full-text (ví dụ không tạo được embedding cho câu hỏi)
 */
public record SearchResponse(String query, boolean vectorSearch, String vectorSearchError,
                             List<RetrievedChunk> results) {
}
