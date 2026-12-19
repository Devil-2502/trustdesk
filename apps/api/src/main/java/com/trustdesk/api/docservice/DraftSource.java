package com.trustdesk.api.docservice;

/** Một đoạn nguồn gửi cho LLM. id là id của chunk trong database, để kiểm tra lại trích dẫn. */
public record DraftSource(long id, String heading, String text) {
}
