package com.trustdesk.api.answering;

public enum AnswerType {
    YES, NO, PARTIAL, NOT_ENOUGH_INFORMATION;

    static AnswerType parse(String value) {
        try {
            return value == null ? NOT_ENOUGH_INFORMATION : valueOf(value);
        } catch (IllegalArgumentException e) {
            return NOT_ENOUGH_INFORMATION;
        }
    }
}
