package com.teampulse.habit.api;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.Size;

public class PatchHabitRequest {

    @Size(max = 120)
    private String title;

    @Size(max = 64)
    private String activityType;

    @Size(max = 32)
    private String cadence;

    @JsonSetter(value = "title", nulls = Nulls.FAIL)
    public void setTitle(String title) {
        this.title = trimNonBlank(title, "title");
    }

    @JsonSetter(value = "activityType", nulls = Nulls.FAIL)
    public void setActivityType(String activityType) {
        this.activityType = trimNonBlank(activityType, "activityType");
    }

    @JsonSetter(value = "cadence", nulls = Nulls.FAIL)
    public void setCadence(String cadence) {
        this.cadence = trimNonBlank(cadence, "cadence");
    }

    public String getTitle() {
        return title;
    }

    public String getActivityType() {
        return activityType;
    }

    public String getCadence() {
        return cadence;
    }

    public boolean hasChanges() {
        return title != null || activityType != null || cadence != null;
    }

    private String trimNonBlank(String value, String field) {
        if (value == null) {
            throw new IllegalArgumentException(field + " must not be null.");
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return trimmed;
    }
}
