package com.teampulse.habit.security;

public class IdentityUnavailableException extends RuntimeException {

    public IdentityUnavailableException() {
        super("Identity authorization is unavailable.");
    }

    public IdentityUnavailableException(Throwable cause) {
        super("Identity authorization is unavailable.", cause);
    }
}