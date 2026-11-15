package com.teampulse.habit.web;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration
public class WebConfiguration {

    @Bean
    FilterRegistrationBean<PrivateHabitCacheControlFilter> privateHabitCacheControlFilter() {
        FilterRegistrationBean<PrivateHabitCacheControlFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new PrivateHabitCacheControlFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}
