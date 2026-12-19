package com.trustdesk.api.questionnaire;

public enum QuestionnaireStatus {
    /** Tạo tay, chưa có file. */
    NEW,
    /** Đã upload file Excel, chưa chọn cột. */
    UPLOADED,
    /** Đã chọn cột và tách xong câu hỏi. */
    MAPPED
}
