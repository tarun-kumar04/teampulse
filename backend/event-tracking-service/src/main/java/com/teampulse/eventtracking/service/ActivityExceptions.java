package com.teampulse.eventtracking.service;

public final class ActivityExceptions {
    private ActivityExceptions() { }
    public static class InvalidRequest extends RuntimeException {
        public InvalidRequest(String message) { super(message); }
    }
    public static class Conflict extends RuntimeException {
        public Conflict(String message) { super(message); }
    }
    public static class Forbidden extends RuntimeException { }
    public static class HabitReferenceUnavailable extends RuntimeException { }
}