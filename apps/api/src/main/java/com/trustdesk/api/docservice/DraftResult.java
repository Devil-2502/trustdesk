package com.trustdesk.api.docservice;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** @param answerType YES, NO, PARTIAL hoặc NOT_ENOUGH_INFORMATION */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DraftResult(String model, String answer, @JsonProperty("answer_type") String answerType,
                          List<DraftCitation> citations) {
}
