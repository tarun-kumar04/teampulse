package com.teampulse.challenge.config;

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
    OpenAPI challengeServiceOpenAPI() {
        return new OpenAPI()
                .info(new Info().title("TeamPulse Challenge Service API")
                        .description("Team challenges, employee participation, challenge progress, and badge APIs.")
                        .version("1.0"))
                .components(new Components().addSecuritySchemes("bearerAuth",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                                .description("Short-lived TeamPulse employee access token.")));
    }

    @Bean
    OpenApiCustomizer challengeSecurityRequirements() {
        return openApi -> openApi.getPaths().values().forEach(item -> item.readOperations().forEach(operation ->
                operation.addSecurityItem(new SecurityRequirement().addList("bearerAuth"))));
    }
}
