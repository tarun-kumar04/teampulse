package com.teampulse.identity.config;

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
    OpenAPI identityServiceOpenAPI() {
        return new OpenAPI()
                .info(new Info().title("TeamPulse Identity Service API")
                        .description("Employee identity, authentication, team membership, and authorization metadata APIs.")
                        .version("1.0"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").bearerFormat("JWT")
                                .description("Short-lived TeamPulse employee access token."))
                        .addSecuritySchemes("workloadBearer", new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").description("Configured workload token for the internal membership authorization API.")));
    }

    @Bean
    OpenApiCustomizer identitySecurityRequirements() {
        return openApi -> openApi.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
            if (path.startsWith("/internal/")) {
                operation.addSecurityItem(new SecurityRequirement().addList("workloadBearer"));
            } else if (!path.equals("/v1/auth/login")) {
                operation.addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
            }
        }));
    }
}
