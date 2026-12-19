package com.trustdesk.api.excel;

public class InvalidSpreadsheetException extends RuntimeException {

    public InvalidSpreadsheetException(String message) {
        super(message);
    }

    public InvalidSpreadsheetException(String message, Throwable cause) {
        super(message, cause);
    }
}
