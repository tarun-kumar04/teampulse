package com.teampulse.eventtracking.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {
    @Bean
    OpenAPI eventTrackingServiceOpenAPI() {
        return new OpenAPI()
                .info(new Info().title("TeamPulse Event Tracking Service API")
                        .description("Employee-owned activity completion history and streak APIs.")
                        .version("1.0"))
                .components(new Components().addSecuritySchemes("bearerAuth",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                                .description("Short-lived TeamPulse employee access token.")));
    }

    @Bean
    OpenApiCustomizer eventTrackingSecurityRequirements() {
        return openApi -> openApi.getPaths().values().forEach(item -> item.readOperations().forEach(operation ->
                operation.addSecurityItem(new SecurityRequirement().addList("bearerAuth"))));
    }
}
