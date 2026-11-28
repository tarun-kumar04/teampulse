package com.teampulse.habit.service;

import com.teampulse.habit.api.HabitShareResponse;

public record ShareHabitResult(HabitShareResponse response, boolean created) {
}