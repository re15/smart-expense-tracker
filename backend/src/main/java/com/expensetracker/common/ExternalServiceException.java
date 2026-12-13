package com.expensetracker.common;

/** A third-party API (exchange rates) failed or returned something unusable. Mapped to 503. */
public class ExternalServiceException extends RuntimeException {

    public ExternalServiceException(String message) {
        super(message);
    }

    public ExternalServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
