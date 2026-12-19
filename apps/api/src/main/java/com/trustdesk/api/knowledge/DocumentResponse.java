package com.trustdesk.api.knowledge;

import java.time.LocalDateTime;

/**
 * @param embedded       true nếu mọi chunk đã có embedding (tìm được bằng cả vector lẫn full-text)
 * @param embeddingError lý do chưa có embedding, ví dụ chưa cấu hình GEMINI_API_KEY
 */
public record DocumentResponse(Long id, String title, String originalFilename, String format, int chunkCount,
                               boolean embedded, String embeddingModel, String embeddingError,
                               LocalDateTime createdAt) {

    static DocumentResponse from(KnowledgeDocument d) {
        return new DocumentResponse(d.getId(), d.getTitle(), d.getOriginalFilename(), d.getFormat(),
            d.getChunkCount(), d.getEmbeddingModel() != null, d.getEmbeddingModel(), d.getEmbeddingError(),
            d.getCreatedAt());
    }
}
