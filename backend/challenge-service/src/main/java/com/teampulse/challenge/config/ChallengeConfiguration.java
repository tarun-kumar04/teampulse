package com.teampulse.challenge.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ChallengeConfiguration {
    @Bean
    Clock systemClock() { return Clock.systemUTC(); }
}
