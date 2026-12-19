package com.trustdesk.api.answering;

/** Trích dẫn bị loại, kèm lý do. Hiện ra cho người duyệt thấy AI đã cố trích gì. */
public record RejectedCitation(long chunkId, String quote, String reason) {
}
