package com.trustdesk.api.retrieval;

import java.util.Locale;

/** Cách tìm: mặc định HYBRID. Hai chế độ còn lại dùng để so sánh khi đo chất lượng (eval/). */
public enum SearchMode {
    HYBRID, FULLTEXT, VECTOR;

    public static SearchMode parse(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    boolean usesFullText() {
        return this != VECTOR;
    }

    boolean usesVector() {
        return this != FULLTEXT;
    }
}
