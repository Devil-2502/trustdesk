package com.trustdesk.api.docservice;

import java.util.List;

/**
 * Gọi sang doc-service (FastAPI): cắt tài liệu thành chunk và tạo embedding.
 *
 * Là interface để test có thể thay bằng bản giả, không cần chạy doc-service hay gọi Gemini thật.
 */
public interface DocServiceClient {

    ParsedDocument parse(String filename, byte[] content);

    /**
     * @param task   "document" khi lưu chunk, "query" khi embed câu hỏi lúc tìm kiếm
     * @param titles tiêu đề tài liệu cho từng text (có thể null)
     * @throws EmbeddingUnavailableException khi chưa cấu hình key, hết quota hoặc Gemini lỗi
     */
    Embeddings embed(List<String> texts, String task, List<String> titles);

    /**
     * Nhờ LLM soạn nháp câu trả lời từ các đoạn nguồn. Kết quả chưa được tin: phải qua AnswerVerifier.
     *
     * @throws DraftUnavailableException khi chưa cấu hình key, hết quota hoặc LLM lỗi
     */
    DraftResult draft(String question, List<DraftSource> sources);
}
