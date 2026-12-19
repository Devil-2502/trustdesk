package com.trustdesk.api.docservice;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ParsedDocument(String format, List<ParsedChunk> chunks) {
}
