package com.trustdesk.api.answering;

/**
 * Chi phí AI của một bảng hỏi.
 *
 * @param llmCalls        số lần gọi LLM
 * @param libraryHits     số câu lấy từ kho đã duyệt (không gọi LLM)
 * @param librarySavings  tỉ lệ câu không cần gọi LLM, từ 0 tới 1
 */
public record UsageResponse(long llmCalls, long libraryHits, long promptTokens, long outputTokens,
                            double librarySavings) {

    static UsageResponse of(long llmCalls, long libraryHits, long promptTokens, long outputTokens) {
        long total = llmCalls + libraryHits;
        return new UsageResponse(llmCalls, libraryHits, promptTokens, outputTokens,
            total == 0 ? 0 : (double) libraryHits / total);
    }
}
