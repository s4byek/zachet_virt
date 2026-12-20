package edu.rutmiit.reservation.service.config;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import edu.rutmiit.reservation.service.service.AuditClient;
import edu.rutmiit.reservation.service.service.AuditProtection;
import edu.rutmiit.reservation.service.service.AuditRetry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class AuditHttpClientTest {
    private HttpServer server;
    private final AtomicInteger tokens = new AtomicInteger();
    private final AtomicInteger reads = new AtomicInteger();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final AuditClientConfig config = new AuditClientConfig();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/token", exchange -> {
            tokens.incrementAndGet();
            respond(exchange, 200, "{\"access_token\":\"test-token\",\"token_type\":\"Bearer\",\"expires_in\":3600}");
        });
        server.start();
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void oneTokenRequestAndTwoReadAttemptsThenCachedToken() throws Exception {
        server.createContext("/api/audit", exchange -> {
            int attempt = reads.incrementAndGet();
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-token");
            respond(exchange, attempt == 1 ? 503 : 200, "{\"entries\":[]}");
        });
        var settings = settings();
        try (var transport = config.auditHttpClient(settings)) {
            var client = client(settings, transport);
            assertThat(client.latest(5)).contains("entries");
            assertThat(reads).hasValue(2);
            assertThat(tokens).hasValue(1);
            assertThat(client.latest(5)).contains("entries");
            assertThat(tokens).hasValue(1);
            assertThat(metrics.get("restaurant.audit.retries").counter().count()).isEqualTo(1);
        }
    }

    @Test
    void authorizationFailureDoesNotRetryTheTokenOrCallAudit() throws Exception {
        server.removeContext("/token");
        server.createContext("/token", exchange -> { tokens.incrementAndGet(); respond(exchange, 503, "{\"error\":\"temporarily_unavailable\"}"); });
        server.createContext("/api/audit", exchange -> { reads.incrementAndGet(); respond(exchange, 200, "{}"); });
        var settings = settings();
        try (var transport = config.auditHttpClient(settings)) {
            assertThatThrownBy(() -> client(settings, transport).latest(5))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            failure -> assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
            assertThat(tokens).hasValue(1);
            assertThat(reads).hasValue(0);
        }
    }

    @Test
    void permanentHttpErrorHasOneWireAttempt() throws Exception {
        server.createContext("/api/audit", exchange -> { reads.incrementAndGet(); respond(exchange, 403, "{}"); });
        var settings = settings();
        try (var transport = config.auditHttpClient(settings)) {
            assertThatThrownBy(() -> client(settings, transport).latest(5)).isInstanceOf(ResponseStatusException.class);
            assertThat(reads).hasValue(1);
        }
    }

    @Test
    void transportDoesNotSilentlyRetryADroppedConnection() throws Exception {
        server.createContext("/api/audit", exchange -> { reads.incrementAndGet(); exchange.close(); });
        var settings = settings();
        try (var transport = config.auditHttpClient(settings)) {
            var http = config.auditRestClient(RestClient.builder(), transport, settings);
            assertThatThrownBy(() -> http.get().uri("/api/audit").retrieve().body(String.class))
                    .isInstanceOf(org.springframework.web.client.RestClientException.class);
            assertThat(reads).hasValue(1);
        }
    }

    private AuditSettings settings() {
        return new AuditSettings("http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(100),
                Duration.ofMillis(200), Duration.ofMillis(800), Duration.ofMillis(2600), Duration.ofMillis(100),
                2, Duration.ZERO, Duration.ofSeconds(1), 0.5);
    }

    private AuditClient client(AuditSettings settings, org.apache.hc.client5.http.impl.classic.CloseableHttpClient transport) {
        var registration = ClientRegistration.withRegistrationId("audit-service").clientId("reservation-service")
                .clientSecret("test-secret").authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri(settings.url() + "/token").build();
        var registrations = new InMemoryClientRegistrationRepository(registration);
        var manager = config.authorizedClientManager(registrations, new InMemoryOAuth2AuthorizedClientService(registrations), transport);
        var protection = new AuditProtection(new AuditProtectionSettings(10, 6, 75, Duration.ofSeconds(10), 2, 4), metrics);
        return new AuditClient(manager, config.auditRestClient(RestClient.builder(), transport, settings),
                new AuditRetry(settings, metrics), protection);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
    }
}
