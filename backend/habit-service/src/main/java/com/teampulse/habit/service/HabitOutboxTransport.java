package com.teampulse.habit.service;

/** Transport port for committed outbox events. */
@FunctionalInterface
public interface HabitOutboxTransport {

    void publish(HabitOutboxMessage message);
}