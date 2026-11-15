package com.teampulse.habit.service;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException() {
        super("Idempotency key conflict.");
    }
}
