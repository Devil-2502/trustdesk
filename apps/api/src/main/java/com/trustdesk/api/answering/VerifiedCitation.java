package com.trustdesk.api.answering;

/** Trích dẫn đã được kiểm tra: đoạn nguồn có trong kết quả truy xuất và câu trích có thật trong đó. */
public record VerifiedCitation(Long chunkId, Long documentId, String documentTitle, String heading, String quote,
                               Integer pageStart, Integer pageEnd) {
}
