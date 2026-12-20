package edu.rutmiit.reservation.service.config;

import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("!session-auth")
public class BearerOpenApiConfig {
    @Bean
    OpenApiCustomizer bearerAuthentication() {
        return api -> {
            if (api.getComponents() == null) api.setComponents(new io.swagger.v3.oas.models.Components());
            var schemes = new java.util.LinkedHashMap<String, SecurityScheme>();
            if (api.getComponents().getSecuritySchemes() != null) {
                schemes.putAll(api.getComponents().getSecuritySchemes());
            }
            schemes.remove("sessionAuth");
            api.getComponents().setSecuritySchemes(schemes);
            api.getComponents().addSecuritySchemes("bearerAuth", new SecurityScheme()
                    .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"));
            api.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
                if (operation.getSecurity() != null) {
                    operation.setSecurity(operation.getSecurity().stream()
                            .map(requirement -> requirement.containsKey("sessionAuth")
                                    ? new SecurityRequirement().addList("bearerAuth") : requirement).toList());
                }
            }));
        };
    }
}
