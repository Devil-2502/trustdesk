package com.trustdesk.api.docservice;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Mỗi vector đã được chuẩn hoá về độ dài 1, theo đúng thứ tự text gửi đi. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Embeddings(String model, int dimensions, List<float[]> vectors) {
}
