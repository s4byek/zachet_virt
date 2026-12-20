package edu.rutmiit.reservation.service.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.List;
import java.util.Map;

@Configuration
@Profile("!session-auth")
@EnableMethodSecurity
public class ResourceSecurityConfig {
    @Bean
    SecurityFilterChain resourceSecurity(HttpSecurity http) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
            if (realm == null || !(realm.get("roles") instanceof List<?> roles)) return List.of();
            return roles.stream().filter(role -> "user".equals(role) || "operator".equals(role))
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role.toString().toUpperCase(java.util.Locale.ROOT)))
                    .map(org.springframework.security.core.GrantedAuthority.class::cast).toList();
        });
        return http.authorizeHttpRequests(auth -> auth
                        .requestMatchers(EndpointRequest.to("health", "prometheus")).permitAll()
                        .requestMatchers("/", "/error", "/graphiql", "/graphiql/**", "/swagger-ui.html",
                                "/swagger-ui/**", "/v3/api-docs/**", "/actuator/health", "/actuator/health/**",
                                "/livez", "/readyz").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/tables", "/api/tables/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/deposits/calculate").permitAll()
                        .requestMatchers("/graphql").permitAll()
                        .requestMatchers("/api/operator/**").hasRole("OPERATOR")
                        .requestMatchers("/api/reservations", "/api/reservations/**").hasAnyRole("USER", "OPERATOR")
                        .anyRequest().denyAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable())
                .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }
}
