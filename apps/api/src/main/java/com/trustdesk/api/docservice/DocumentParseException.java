package com.trustdesk.api.docservice;

/** doc-service không đọc được file (sai định dạng, file hỏng, không có chữ...): lỗi của người dùng. */
public class DocumentParseException extends RuntimeException {

    public DocumentParseException(String message) {
        super(message);
    }
}
