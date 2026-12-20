package edu.rutmiit.reservation.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockOidcLogin;

@WebFluxTest(BffController.class)
@Import({SecurityConfig.class, RequestIdWebFilter.class, WebSocketOriginFilter.class, GatewaySecurityTest.Clients.class})
class GatewaySecurityTest {
    @Autowired org.springframework.context.ApplicationContext context;
    WebTestClient client;

    @org.junit.jupiter.api.BeforeEach
    void browser() {
        client = WebTestClient.bindToApplicationContext(context)
                .apply(org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity())
                .configureClient().build();
    }

    @Test
    void anonymousCanOpenCabinetButCannotReadReservations() {
        client.get().uri("/bff/me").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.authenticated").isEqualTo(false);
        client.get().uri("/api/reservations").exchange().expectStatus().isUnauthorized()
                .expectHeader().exists("X-Request-ID");
        client.get().uri("/ws/notifications").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void customerCannotOpenOperatorPagesOrSendPostWithoutCsrf() {
        var customer = client.mutateWith(mockOidcLogin().authorities(new SimpleGrantedAuthority("ROLE_USER")));
        customer.get().uri("/notifications/").exchange().expectStatus().isForbidden();
        customer.get().uri("/ws/notifications").exchange().expectStatus().isForbidden();
        customer.get().uri("/api/operator/audit").exchange().expectStatus().isForbidden();
        customer.post().uri("/api/reservations").exchange().expectStatus().isForbidden()
                .expectHeader().exists("X-Request-ID");
        customer.get().uri("/bff/me").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.roles[0]").isEqualTo("ROLE_USER");
    }

    @Test
    void websocketOriginIsCheckedBeforeUpgradingTheConnection() {
        var operator = client.mutateWith(mockOidcLogin().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")));
        operator.get().uri("/ws/notifications").header("Origin", "http://untrusted.example")
                .exchange().expectStatus().isForbidden();
        operator.get().uri("/ws/notifications").header("Origin", "http://localhost:8088")
                .exchange().expectStatus().isNotFound();
    }

    @TestConfiguration
    @org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity
    static class Clients {
        @Bean
        ReactiveClientRegistrationRepository registrations() {
            return new InMemoryReactiveClientRegistrationRepository(ClientRegistration.withRegistrationId("keycloak")
                    .clientId("restaurant-bff").clientSecret("test-secret")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .scope("openid", "profile").authorizationUri("http://identity/authorize")
                    .tokenUri("http://identity/token").jwkSetUri("http://identity/jwks")
                    .issuerUri("http://identity").userNameAttributeName("sub").build());
        }
    }
}
