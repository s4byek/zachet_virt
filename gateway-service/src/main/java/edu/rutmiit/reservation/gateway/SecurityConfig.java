package edu.rutmiit.reservation.gateway;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.oidc.web.server.logout.OidcClientInitiatedServerLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.RedirectServerAuthenticationEntryPoint;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Configuration
public class SecurityConfig {
    @Bean
    ServerOAuth2AuthorizedClientRepository authorizedClientsInWebSession() {
        return new WebSessionServerOAuth2AuthorizedClientRepository();
    }

    @Bean
    ReactiveOAuth2AuthorizedClientManager authorizedClientManager(
            ReactiveClientRegistrationRepository registrations,
            ServerOAuth2AuthorizedClientRepository clients) {
        var manager = new DefaultReactiveOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(ReactiveOAuth2AuthorizedClientProviderBuilder.builder()
                .authorizationCode().refreshToken().build());
        return manager;
    }

    @Bean
    GrantedAuthoritiesMapper oidcAuthorities() {
        return authorities -> {
            var result = new HashSet<GrantedAuthority>(authorities);
            authorities.forEach(authority -> {
                if (authority instanceof OidcUserAuthority oidc) {
                    Map<String, Object> realm = oidc.getIdToken().getClaimAsMap("realm_access");
                    if (realm != null && realm.get("roles") instanceof List<?> roles) {
                        if (roles.contains("user")) result.add(new SimpleGrantedAuthority("ROLE_USER"));
                        if (roles.contains("operator")) result.add(new SimpleGrantedAuthority("ROLE_OPERATOR"));
                    }
                }
            });
            return result;
        };
    }

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http,
            ReactiveClientRegistrationRepository registrations) {
        var logout = new OidcClientInitiatedServerLogoutSuccessHandler(registrations);
        logout.setPostLogoutRedirectUri("{baseUrl}/");
        return http
                .authorizeExchange(auth -> auth
                        .pathMatchers("/", "/index.html", "/favicon.ico",
                                "/bff/csrf", "/bff/me", "/oauth2/**", "/login/**",
                                "/actuator/health", "/actuator/health/**",
                                "/actuator/prometheus", "/livez", "/readyz").permitAll()
                        .pathMatchers(HttpMethod.GET, "/api/tables", "/api/tables/**").permitAll()
                        .pathMatchers(HttpMethod.POST, "/api/deposits/calculate").permitAll()
                        .pathMatchers("/api/operator/**", "/notifications", "/notifications/**",
                                "/ws/notifications").hasRole("OPERATOR")
                        .pathMatchers("/api/reservations", "/api/reservations/**", "/graphql")
                                .hasAnyRole("USER", "OPERATOR")
                        .anyExchange().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint((exchange, failure) -> {
                    String path = exchange.getRequest().getPath().value();
                    if (path.startsWith("/api/") || path.equals("/graphql") || path.startsWith("/ws/")) {
                        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                        return exchange.getResponse().setComplete();
                    }
                    return new RedirectServerAuthenticationEntryPoint("/oauth2/authorization/keycloak")
                            .commence(exchange, failure);
                }))
                .oauth2Login(Customizer.withDefaults())
                .oauth2Client(Customizer.withDefaults())
                .logout(config -> config.logoutSuccessHandler(logout))
                .build();
    }
}
