package com.teampulse.habit.api;

import java.util.List;

public record SharedHabitCollectionResponse(List<SharedHabitResponse> items, String nextCursor) {
}