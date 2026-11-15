package com.teampulse.habit.service;

public class HabitNotFoundException extends RuntimeException {

    public HabitNotFoundException() {
        super("Habit not found.");
    }
}
