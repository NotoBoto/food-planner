package de.foodplanner.api.admin;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityScheme;
import tools.jackson.databind.json.JsonMapper;

/** Hängt den {@link AdminKeyFilter} nur vor {@code /api/v1/admin/**}; alle übrigen Endpunkte bleiben offen (§5.3). */
@Configuration
@EnableConfigurationProperties(AdminProperties.class)
class AdminConfig {

    /** Muster des Servlet-Containers: trifft {@code /api/v1/admin} und alles darunter. */
    static final String ADMIN_PATHS = "/api/v1/admin/*";

    /** Name des Sicherheitsschemas in der Spezifikation; damit fragt Swagger UI den Schlüssel einmal ab. */
    static final String OPENAPI_SCHEME = "adminKey";

    @Bean
    FilterRegistrationBean<AdminKeyFilter> adminKeyFilter(AdminProperties properties, JsonMapper jsonMapper) {
        FilterRegistrationBean<AdminKeyFilter> registration =
                new FilterRegistrationBean<>(new AdminKeyFilter(properties, jsonMapper));
        registration.addUrlPatterns(ADMIN_PATHS);
        return registration;
    }

    @Bean
    OpenApiCustomizer adminKeySecurityScheme() {
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents().addSecuritySchemes(OPENAPI_SCHEME, new SecurityScheme()
                    .type(SecurityScheme.Type.APIKEY)
                    .in(SecurityScheme.In.HEADER)
                    .name(AdminKeyFilter.HEADER));
        };
    }
}
