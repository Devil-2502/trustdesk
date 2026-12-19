package com.trustdesk.api.docservice;

/** Không soạn được câu trả lời lúc này: chưa có key, hết quota, LLM lỗi hoặc trả sai định dạng. */
public class DraftUnavailableException extends RuntimeException {

    public DraftUnavailableException(String message) {
        super(message);
    }
}
