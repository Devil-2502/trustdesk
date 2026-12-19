package com.trustdesk.api.docservice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Trích dẫn do LLM tự khai: CHƯA được tin, phải qua AnswerVerifier. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DraftCitation(@JsonProperty("source_id") long sourceId, String quote) {
}
