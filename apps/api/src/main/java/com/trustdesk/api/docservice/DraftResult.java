package com.trustdesk.api.docservice;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * @param answerType   YES, NO, PARTIAL hoặc NOT_ENOUGH_INFORMATION
 * @param promptTokens số token đầu vào Gemini báo lại (null nếu không có)
 * @param outputTokens số token đầu ra, gồm cả token "suy nghĩ" nếu model có
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DraftResult(String model, String answer, @JsonProperty("answer_type") String answerType,
                          List<DraftCitation> citations,
                          @JsonProperty("prompt_tokens") Integer promptTokens,
                          @JsonProperty("output_tokens") Integer outputTokens) {

    @JsonCreator
    public DraftResult {
    }

    public DraftResult(String model, String answer, String answerType, List<DraftCitation> citations) {
        this(model, answer, answerType, citations, null, null);
    }
}
