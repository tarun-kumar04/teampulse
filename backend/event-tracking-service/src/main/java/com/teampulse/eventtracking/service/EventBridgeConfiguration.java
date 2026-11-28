package com.teampulse.eventtracking.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;

import java.net.URI;

@Configuration
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class EventBridgeConfiguration {
    @Bean(destroyMethod = "close")
    @Profile("local")
    EventBridgeClient localEventBridgeClient(
            @Value("${teampulse.eventbridge.region:us-east-1}") String region,
            @Value("${teampulse.eventbridge.endpoint:http://localhost:4566}") String endpoint,
            @Value("${teampulse.eventbridge.access-key-id:test}") String accessKeyId,
            @Value("${teampulse.eventbridge.secret-access-key:test}") String secretAccessKey) {
        return EventBridgeClient.builder()
                .region(Region.of(region))
                .endpointOverride(URI.create(endpoint))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(accessKeyId, secretAccessKey)))
                .build();
    }

    @Bean(destroyMethod = "close")
    @Profile("!local")
    EventBridgeClient eventBridgeClient(@Value("${teampulse.eventbridge.region}") String region) {
        // Omitting credentialsProvider deliberately uses the AWS SDK default provider chain.
        return EventBridgeClient.builder().region(Region.of(region)).build();
    }
}