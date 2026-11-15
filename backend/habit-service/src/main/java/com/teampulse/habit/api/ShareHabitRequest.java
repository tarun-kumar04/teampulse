package com.teampulse.habit.api;

import com.teampulse.habit.domain.SharedHabitField;

import java.util.List;

public record ShareHabitRequest(List<SharedHabitField> sharedFields) {
}