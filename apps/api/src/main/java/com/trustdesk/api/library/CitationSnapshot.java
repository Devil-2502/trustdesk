package com.trustdesk.api.library;

/** Một trích dẫn được lưu kèm câu trả lời đã duyệt, để khi dùng lại vẫn chỉ được nguồn. */
public record CitationSnapshot(Long chunkId, String documentTitle, String heading, String quote,
                               Integer pageStart, Integer pageEnd) {
}
