package com.teampulse.eventtracking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class EventTrackingApplication {
    public static void main(String[] args) {
        SpringApplication.run(EventTrackingApplication.class, args);
    }
}