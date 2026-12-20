package edu.rutmiit.reservation.auditservice;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@Testcontainers(disabledWithoutDocker = true)
class AuditJwtHttpTest {

    @Container
    static PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17.6-alpine")
            .withDatabaseName("restaurant_audit");

    private static final RSAKey KEY;
    private static final HttpServer JWKS;
    private static final String ISSUER;

    static {
        try {
            KEY = new RSAKeyGenerator(2048).keyID("audit-test-key").generate();
            JWKS = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            ISSUER = "http://127.0.0.1:" + JWKS.getAddress().getPort();
            JWKS.createContext("/jwks", exchange -> {
                byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(body);
                }
            });
            JWKS.start();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", database::getJdbcUrl);
        properties.add("spring.datasource.username", database::getUsername);
        properties.add("spring.datasource.password", database::getPassword);
        properties.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        properties.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> ISSUER + "/jwks");
    }

    @LocalServerPort
    int port;

    @AfterAll
    static void stopKeys() {
        JWKS.stop(0);
    }

    @Test
    void serviceAndOperatorHaveSeparateAccess() throws Exception {
        String service = token(KEY, ISSUER, "audit-service", "service", 300);
        String operator = token(KEY, ISSUER, "audit-service", "operator", 300);

        assertThat(call("/api/audit", service)).isEqualTo(200);
        assertThat(call("/api/audit/operator/info", service)).isEqualTo(403);
        assertThat(call("/api/audit", operator)).isEqualTo(403);
        assertThat(call("/api/audit/operator/info", operator)).isEqualTo(200);
    }

    @Test
    void changedSignatureIsRejected() throws Exception {
        String service = token(KEY, ISSUER, "audit-service", "service", 300);
        String[] parts = service.split("\\.");
        String signature = parts[2];
        parts[2] = (signature.startsWith("A") ? "B" : "A") + signature.substring(1);
        String changed = String.join(".", parts);

        assertThat(call("/api/audit", service)).isEqualTo(200);
        assertThat(call("/api/audit", changed)).isEqualTo(401);
    }

    @Test
    void invalidTokensAreRejected() throws Exception {
        assertThat(call("/api/audit", null)).isEqualTo(401);
        assertThat(call("/api/audit", "not-a-jwt")).isEqualTo(401);
        assertThat(call("/api/audit", token(KEY, ISSUER, "other-api", "service", 300))).isEqualTo(401);
        assertThat(call("/api/audit", token(KEY, ISSUER + "/other", "audit-service", "service", 300)))
                .isEqualTo(401);
        assertThat(call("/api/audit", token(KEY, ISSUER, "audit-service", "service", -120)))
                .isEqualTo(401);
        RSAKey otherKey = new RSAKeyGenerator(2048).keyID(KEY.getKeyID()).generate();
        assertThat(call("/api/audit", token(otherKey, ISSUER, "audit-service", "service", 300)))
                .isEqualTo(401);
        assertThat(call("/api/audit", token(KEY, ISSUER, "audit-service", "admin", 300)))
                .isEqualTo(403);
    }

    private int call(String path, String token) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
            if (token != null) {
                request.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> response = client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.headers().allValues("set-cookie")).isEmpty();
            return response.statusCode();
        }
    }

    private String token(RSAKey key, String issuer, String audience, String role, long expiresIn) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("test-service")
                .audience(audience)
                .issueTime(Date.from(now.minusSeconds(10)))
                .expirationTime(Date.from(now.plusSeconds(expiresIn)))
                .claim("realm_access", Map.of("roles", List.of(role)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
