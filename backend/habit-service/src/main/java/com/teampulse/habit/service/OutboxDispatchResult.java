package com.teampulse.habit.service;

public enum OutboxDispatchResult {
    PUBLISHED,
    RETRY_SCHEDULED,
    TERMINAL_FAILURE,
    NOTHING_READY
}