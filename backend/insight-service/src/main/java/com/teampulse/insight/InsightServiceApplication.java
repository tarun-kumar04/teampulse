package com.teampulse.insight;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class InsightServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(InsightServiceApplication.class, args);
    }
}
