package com.trustdesk.api.retrieval;

/**
 * Một chunk tìm được, kèm lý do nó được chọn.
 *
 * @param fullTextRank hạng trong kết quả full-text (1 là tốt nhất), null nếu không có trong top
 * @param vectorRank   hạng trong kết quả vector, null nếu không có trong top hoặc không có embedding
 */
public record RetrievedChunk(Long chunkId, Long documentId, String documentTitle, String heading, String text,
                             Integer pageStart, Integer pageEnd, double score,
                             Integer fullTextRank, Integer vectorRank) {
}
