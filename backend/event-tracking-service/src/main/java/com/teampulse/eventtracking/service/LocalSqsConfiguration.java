package com.teampulse.eventtracking.service;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;

@Configuration
@Profile("local")
@ConditionalOnProperty(name = "teampulse.local.sqs.enabled", havingValue = "true")
public class LocalSqsConfiguration {
    @Bean(destroyMethod = "close")
    SqsClient localSqsClient(
            @Value("${teampulse.local.sqs.region:us-east-1}") String region,
            @Value("${teampulse.local.sqs.endpoint:http://localhost:4566}") String endpoint,
            @Value("${teampulse.local.sqs.access-key-id:test}") String accessKeyId,
            @Value("${teampulse.local.sqs.secret-access-key:test}") String secretAccessKey) {
        return SqsClient.builder()
                .region(Region.of(region))
                .endpointOverride(URI.create(endpoint))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(accessKeyId, secretAccessKey)))
                .build();
    }
}