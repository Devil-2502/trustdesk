package com.trustdesk.api.docservice;

/** Không tạo được embedding lúc này. Tài liệu vẫn được lưu và vẫn tìm được bằng full-text. */
public class EmbeddingUnavailableException extends RuntimeException {

    public EmbeddingUnavailableException(String message) {
        super(message);
    }
}
