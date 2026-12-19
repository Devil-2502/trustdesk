package com.trustdesk.api.docservice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Một đoạn văn bản do doc-service cắt ra. Số trang chỉ có với PDF. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ParsedChunk(
    int index,
    String heading,
    String text,
    int tokens,
    @JsonProperty("page_start") Integer pageStart,
    @JsonProperty("page_end") Integer pageEnd) {
}
