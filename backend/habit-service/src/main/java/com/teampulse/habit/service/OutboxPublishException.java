package com.teampulse.habit.service;

public class OutboxPublishException extends RuntimeException {

    private final String failureCode;
    private final boolean retryable;

    public OutboxPublishException(String failureCode, boolean retryable, Throwable cause) {
        super("EventBridge publish failed: " + sanitize(failureCode), cause);
        this.failureCode = sanitize(failureCode);
        this.retryable = retryable;
    }

    public String failureCode() {
        return failureCode;
    }

    public boolean retryable() {
        return retryable;
    }

    private static String sanitize(String failureCode) {
        if (failureCode == null || failureCode.isBlank()) {
            return "UNKNOWN_EVENTBRIDGE_FAILURE";
        }
        String safeCode = failureCode.replaceAll("[^A-Za-z0-9_.-]", "_");
        return safeCode.length() <= 128 ? safeCode : safeCode.substring(0, 128);
    }
}