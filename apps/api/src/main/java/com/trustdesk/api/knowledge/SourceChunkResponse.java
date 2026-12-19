package com.trustdesk.api.knowledge;

/** Một đoạn nguồn kèm tên tài liệu: để giao diện mở đúng đoạn mà một trích dẫn trỏ tới. */
public record SourceChunkResponse(Long id, Long documentId, String documentTitle, String heading, String text,
                                  Integer pageStart, Integer pageEnd) {
}
