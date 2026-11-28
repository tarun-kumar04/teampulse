package com.teampulse.challenge.service;

public final class ChallengeExceptions {
    private ChallengeExceptions() { }

    public static class NotFound extends RuntimeException { }
    public static class Conflict extends RuntimeException {
        public Conflict(String message) { super(message); }
    }
    public static class InvalidRequest extends RuntimeException {
        public InvalidRequest(String message) { super(message); }
    }
    public static class Forbidden extends RuntimeException {
        public Forbidden(String message) { super(message); }
    }
}
