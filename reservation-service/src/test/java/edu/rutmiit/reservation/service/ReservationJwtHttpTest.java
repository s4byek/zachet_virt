package edu.rutmiit.reservation.service;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import edu.rutmiit.reservation.service.config.AuditProtectionSettings;
import edu.rutmiit.reservation.service.service.AuditProtection;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.HttpServerErrorException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.rabbitmq.listener.simple.auto-startup=false", "app.outbox.enabled=false"})
@Testcontainers(disabledWithoutDocker = true)
class ReservationJwtHttpTest {

    @Container
    static PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17.6-alpine")
            .withDatabaseName("restaurant_reservations");

    private static final RSAKey KEY;
    private static final HttpServer JWKS;
    private static final String ISSUER;

    static {
        try {
            KEY = new RSAKeyGenerator(2048).keyID("reservation-test-key").generate();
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

    @Autowired
    AuditProtection auditProtection;

    @Autowired
    AuditProtectionSettings auditProtectionSettings;

    @AfterAll
    static void stopKeys() {
        JWKS.stop(0);
    }

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    edu.rutmiit.reservation.service.event.ReservationEventPublisher events;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    edu.rutmiit.reservation.service.event.DepositEventPublisher deposits;

    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    private final com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
    private static final String ALICE = "11111111-1111-4111-8111-111111111111";
    private static final String BOB = "22222222-2222-4222-8222-222222222222";

    @Test
    void ownershipSurvivesUsernameChangeAndCannotBeClaimedByName() throws Exception {
        String alice = token(ALICE, "alice", "reservation-service", "user");
        String start = java.time.LocalDate.now().plusDays(19).atTime(18, 0).toString();
        String end = java.time.LocalDate.now().plusDays(19).atTime(19, 0).toString();
        String body = """
                {"guestName":"JWT Guest","phone":"+70000000000","guestsCount":2,
                 "startTime":"%s","endTime":"%s","hallType":"MAIN"}
                """.formatted(start, end);
        var created = call("/api/reservations", "POST", alice, body);
        assertThat(created.statusCode()).isEqualTo(201);
        long id = json.readTree(created.body()).path("id").asLong();
        assertThat(call("/api/reservations/" + id, "GET",
                token(ALICE, "new-alice-name", "reservation-service", "user"), null).statusCode()).isEqualTo(200);
        assertThat(call("/api/reservations/" + id, "GET",
                token(BOB, "alice", "reservation-service", "user"), null).statusCode()).isEqualTo(403);
        assertThat(call("/api/reservations/" + id + "/cancel", "POST",
                token(BOB, "bob", "reservation-service", "user"), "").statusCode()).isEqualTo(403);
        assertThat(call("/api/reservations", "GET",
                token(java.util.UUID.randomUUID().toString(), "alice", "reservation-service", "user"), null)
                .statusCode()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT owner_id FROM reservations WHERE id = ?", Long.class, id))
                .isEqualTo(jdbc.queryForObject("SELECT id FROM app_users WHERE username = 'alice'", Long.class));
    }

    @Test
    void jwtAudienceRolesAndCorrelationAreCheckedBeforeBusinessCode() throws Exception {
        assertThat(call("/api/tables", "GET", null, null).statusCode()).isEqualTo(200);
        var denied = call("/api/reservations", "GET", null, null);
        assertThat(denied.statusCode()).isEqualTo(401);
        assertThat(denied.headers().firstValue("X-Request-ID")).isPresent();
        assertThat(call("/api/reservations", "GET", token(ALICE, "alice", "audit-service", "user"), null)
                .statusCode()).isEqualTo(401);
        assertThat(call("/api/reservations", "GET", token(ALICE, "alice", "reservation-service", "service"), null)
                .statusCode()).isEqualTo(403);
        assertThat(call("/api/reservations", "GET", token(null, "alice", "reservation-service", "user"), null)
                .statusCode()).isEqualTo(403);
        assertThat(call("/api/operator/diagnostics", "GET", token(ALICE, "alice", "reservation-service", "user"), null)
                .statusCode()).isEqualTo(403);
        assertThat(call("/api/operator/diagnostics", "GET",
                token("33333333-3333-4333-8333-333333333333", "operator", "reservation-service", "operator"), null)
                .statusCode()).isEqualTo(200);
        var graphql = call("/graphql", "POST", token(BOB, "bob", "reservation-service", "user"),
                "{\"query\":\"{ reservation(id: 1) { id } }\"}");
        assertThat(graphql.statusCode()).isEqualTo(200);
        assertThat(graphql.body()).contains("errors");
        var schema = call("/v3/api-docs", "GET", null, null);
        assertThat(schema.body()).contains("bearerAuth").doesNotContain("sessionAuth");
    }

    @Test
    void auditProtectionPreservesAccessAndValidationErrors() throws Exception {
        for (int i = 0; i < auditProtectionSettings.minimumCalls(); i++) {
            assertThatThrownBy(() -> auditProtection.execute(() -> {
                throw new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE);
            })).isInstanceOf(HttpServerErrorException.class);
        }

        String path = "/api/operator/audit";
        String alice = token(ALICE, "alice", "reservation-service", "user");
        String operator = token("33333333-3333-4333-8333-333333333333", "operator", "reservation-service", "operator");
        var rejected = call(path, "GET", operator, null);
        assertThat(rejected.statusCode()).isEqualTo(503);
        assertThat(json.readTree(rejected.body()).path("type").asText()).endsWith("/audit-circuit-open");
        assertThat(call(path, "GET", null, null).statusCode()).isEqualTo(401);
        assertThat(call(path, "GET", alice, null).statusCode()).isEqualTo(403);
        assertThat(call(path + "?limit=oops", "GET", operator, null).statusCode()).isEqualTo(400);
        assertThat(call("/api/tables", "GET", null, null).statusCode()).isEqualTo(200);
        assertThat(call("/api/reservations", "GET", alice, null).statusCode()).isEqualTo(200);
    }

    @Test
    void calculationDetailsAreVisibleOnlyToOperatorInRestAndGraphql() throws Exception {
        String alice = token(ALICE, "alice", "reservation-service", "user");
        String operator = token("33333333-3333-4333-8333-333333333333", "operator", "reservation-service", "operator");
        String start = java.time.LocalDate.now().plusDays(23).atTime(18, 0).toString();
        String end = java.time.LocalDate.now().plusDays(23).atTime(19, 0).toString();
        String body = bookingBody(start, end);
        for (String visitor : new String[]{null, alice}) {
            var response = call("/api/deposits/calculate", "POST", visitor, body);
            assertThat(response.statusCode()).isEqualTo(200);
            var preview = json.readTree(response.body());
            assertThat(preview.size()).isEqualTo(1);
            assertThat(preview.path("roundedAmount").asInt()).isPositive();
        }
        var detailed = call("/api/deposits/calculate", "POST", operator, body);
        assertThat(detailed.statusCode()).isEqualTo(200);
        assertThat(json.readTree(detailed.body()).path("baseDeposit").asInt()).isEqualTo(1000);
        assertThat(json.readTree(detailed.body()).path("explanation").asText())
                .contains("Базовый депозит", "Коэффициенты").doesNotContain("Base amount", "Multipliers");

        String query = """
                { calculateDeposit(input: {guestsCount:2, startTime:"%s", endTime:"%s", hallType:MAIN})
                  { roundedAmount baseDeposit dayMultiplier explanation } }
                """.formatted(start + ":00Z", end + ":00Z");
        var publicGraphql = graphql(alice, query);
        assertThat(publicGraphql.has("errors")).as(publicGraphql.toString()).isFalse();
        assertThat(publicGraphql.at("/data/calculateDeposit/baseDeposit").isNull()).isTrue();
        assertThat(publicGraphql.at("/data/calculateDeposit/dayMultiplier").isNull()).isTrue();
        assertThat(publicGraphql.at("/data/calculateDeposit/explanation").isNull()).isTrue();
        assertThat(graphql(operator, query).at("/data/calculateDeposit/explanation").asText())
                .contains("Коэффициенты");

        var created = call("/api/reservations", "POST", alice, body);
        assertThat(created.statusCode()).isEqualTo(201);
        long id = json.readTree(created.body()).path("id").asLong();
        assertPublicReservation(created);
        assertPublicReservation(call("/api/reservations/" + id, "GET", alice, null));
        assertThat(call("/api/reservations", "GET", alice, null).body()).doesNotContain("depositBreakdown");
        assertPublicReservation(call("/api/reservations/" + id, "PUT", alice, body));
        assertPublicReservation(call("/api/reservations/" + id, "PATCH", alice, "{\"guestName\":\"Changed Guest\"}"));
        String ownQuery = "{ reservation(id: \"" + id + "\") { id depositAmount depositBreakdown { baseDeposit explanation } } }";
        assertThat(graphql(alice, ownQuery).at("/data/reservation/depositBreakdown").isNull()).isTrue();
        assertThat(graphql(operator, ownQuery).at("/data/reservation/depositBreakdown/baseDeposit").asInt())
                .isEqualTo(1000);
        assertThat(json.readTree(call("/api/reservations/" + id, "GET", operator, null).body())
                .at("/depositBreakdown/explanation").asText()).contains("Базовый депозит");
        assertPublicReservation(call("/api/reservations/" + id + "/pay", "POST", alice, ""));
        assertPublicReservation(call("/api/reservations/" + id + "/pay", "POST", alice, ""));
        assertPublicReservation(call("/api/reservations/" + id + "/cancel", "POST", alice, ""));
        assertPublicReservation(call("/api/reservations/" + id + "/cancel", "POST", alice, ""));
    }

    @Test
    void crossDayIntervalsAreRejectedInRestAndGraphql() throws Exception {
        String alice = token(ALICE, "alice", "reservation-service", "user");
        var day = java.time.LocalDate.now().plusDays(24);
        String start = day.atTime(23, 30).toString();
        String end = day.plusDays(1).atStartOfDay().toString();
        String body = bookingBody(start, end);
        for (String path : new String[]{"/api/deposits/calculate", "/api/reservations"}) {
            var response = call(path, "POST", alice, body);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).contains("одного календарного дня");
        }
        var availability = call("/api/tables/available?startTime=" + start + "&endTime=" + end + "&guestsCount=2",
                "GET", null, null);
        assertThat(availability.statusCode()).isEqualTo(400);
        String query = """
                { calculateDeposit(input: {guestsCount:2, startTime:"%s", endTime:"%s"}) { roundedAmount } }
                """.formatted(start + ":00Z", end + ":00Z");
        assertThat(graphql(alice, query).path("errors").toString()).contains("одного календарного дня");
        String mutation = """
                mutation { createReservation(input: {guestName:"One Day Guest", phone:"+70000000000",
                  guestsCount:2, startTime:"%s", endTime:"%s"}) { id } }
                """.formatted(start + ":00Z", end + ":00Z");
        assertThat(graphql(alice, mutation).path("errors").toString()).contains("одного календарного дня");

        String sameDayEnd = day.atTime(23, 30).toString();
        String sameDayStart = day.atTime(18, 0).toString();
        var created = call("/api/reservations", "POST", alice, bookingBody(sameDayStart, sameDayEnd));
        assertThat(created.statusCode()).isEqualTo(201);
        long id = json.readTree(created.body()).path("id").asLong();
        assertThat(call("/api/reservations/" + id, "PUT", alice, body).statusCode()).isEqualTo(400);
        assertThat(call("/api/reservations/" + id, "PATCH", alice,
                "{\"endTime\":\"" + end + "\"}").statusCode()).isEqualTo(400);
        assertThat(json.readTree(call("/api/reservations/" + id, "GET", alice, null).body())
                .path("endTime").asText()).startsWith(sameDayEnd);
        String excessiveGuests = """
                { calculateDeposit(input: {guestsCount:2147483647, startTime:"%s", endTime:"%s"}) { roundedAmount } }
                """.formatted(sameDayStart + ":00Z", sameDayEnd + ":00Z");
        assertThat(graphql(alice, excessiveGuests).path("errors").toString()).contains("от 1 до 30");
    }

    @Test
    void idempotentRestCreationChecksHeadersAndUsesStableAuthenticatedOwner() throws Exception {
        String alice = token(ALICE, "alice", "reservation-service", "user");
        String key = java.util.UUID.randomUUID().toString();
        var day = java.time.LocalDate.now().plusDays(45);
        String body = bookingBody(day.atTime(18, 0).toString(), day.atTime(19, 0).toString());
        String path = "/api/reservations/idempotent";
        var first = call(path, "POST", alice, body, key);
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(first.headers().firstValue("Idempotency-Replayed")).contains("false");
        var repeat = call(path, "POST", token(ALICE, "renamed-alice", "reservation-service", "user"), body, key);
        assertThat(repeat.statusCode()).isEqualTo(201);
        assertThat(repeat.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(json.readTree(repeat.body())).isEqualTo(json.readTree(first.body()));
        assertThat(json.readTree(repeat.body()).has("depositBreakdown")).isFalse();
        assertThat(call(path, "POST", alice, body.replace("One Day Guest", "Different Guest"), key).statusCode())
                .isEqualTo(422);
        assertThat(call(path, "POST", alice, body).statusCode()).isEqualTo(400);
        assertThat(call(path, "POST", alice, body, "bad-key").statusCode()).isEqualTo(400);
        assertThat(call(path, "POST", alice, body, '"' + key + '"').statusCode()).isEqualTo(400);
        var bob = call(path, "POST", token(BOB, "bob", "reservation-service", "user"), body, key);
        assertThat(bob.statusCode()).isEqualTo(201);
        assertThat(json.readTree(bob.body()).path("id").asLong()).isNotEqualTo(json.readTree(first.body()).path("id").asLong());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_idempotency WHERE operation_key = ?",
                Integer.class, java.util.UUID.fromString(key))).isEqualTo(2);
    }

    private String bookingBody(String start, String end) {
        return """
                {"guestName":"One Day Guest","phone":"+70000000000","guestsCount":2,
                 "startTime":"%s","endTime":"%s","hallType":"MAIN"}
                """.formatted(start, end);
    }

    private com.fasterxml.jackson.databind.JsonNode graphql(String token, String query) throws Exception {
        var response = call("/graphql", "POST", token, json.writeValueAsString(Map.of("query", query)));
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private void assertPublicReservation(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isBetween(200, 201);
        var reservation = json.readTree(response.body());
        assertThat(reservation.has("depositBreakdown")).isFalse();
        assertThat(reservation.path("depositAmount").asInt()).isPositive();
    }

    private HttpResponse<String> call(String path, String method, String token, String body) throws Exception {
        return call(path, method, token, body, null);
    }

    private HttpResponse<String> call(String path, String method, String token, String body, String key) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .header("X-Request-ID", "bad-id");
            if (token != null) builder.header("Authorization", "Bearer " + token);
            if (key != null) builder.header("Idempotency-Key", key);
            if (body != null) builder.header("Content-Type", "application/json");
            var response = client.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.headers().allValues("set-cookie")).isEmpty();
            assertThat(response.headers().firstValue("X-Request-ID").orElseThrow())
                    .matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
            return response;
        }
    }

    private String token(String subject, String username, String audience, String role) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(subject).audience(audience)
                .issueTime(Date.from(now.minusSeconds(10))).expirationTime(Date.from(now.plusSeconds(300)))
                .claim("preferred_username", username).claim("realm_access", Map.of("roles", List.of(role))).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(KEY));
        return jwt.serialize();
    }
}
