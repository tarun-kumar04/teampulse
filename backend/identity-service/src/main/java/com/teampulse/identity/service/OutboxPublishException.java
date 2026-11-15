package com.teampulse.identity.service;

/** Safe transport failure metadata used to decide whether an outbox event should be retried. */
public class OutboxPublishException extends RuntimeException {
    private final String failureCode;
    private final boolean retryable;

    public OutboxPublishException(String failureCode, boolean retryable, Throwable cause) {
        super("EventBridge rejected the identity outbox event: " + failureCode, cause);
        this.failureCode = failureCode;
        this.retryable = retryable;
    }

    public String failureCode() { return failureCode; }
    public boolean retryable() { return retryable; }
}