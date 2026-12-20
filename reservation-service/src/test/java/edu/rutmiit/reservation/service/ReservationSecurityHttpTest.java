package edu.rutmiit.reservation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.rutmiit.reservation.service.event.ReservationEventPublisher;
import edu.rutmiit.reservation.service.service.AuditClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.outbox.enabled=false")
@org.springframework.test.context.ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker = true)
class ReservationSecurityHttpTest {

    @Container
    static PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17.6-alpine")
            .withDatabaseName("restaurant_reservations");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", database::getJdbcUrl);
        properties.add("spring.datasource.username", database::getUsername);
        properties.add("spring.datasource.password", database::getPassword);
    }

    @LocalServerPort
    int port;

    private final ObjectMapper json = new ObjectMapper();

    @MockitoBean
    ReservationEventPublisher eventPublisher;

    @MockitoBean
    AuditClient auditClient;

    @Test
    void anonymousCustomerAndOperatorHaveDifferentAccessInRestAndGraphql() throws Exception {
        Browser alice = new Browser();
        assertThat(alice.get("/api/tables").statusCode()).isEqualTo(200);
        assertThat(alice.get("/v3/api-docs").body()).contains("sessionAuth").doesNotContain("bearerAuth");
        assertThat(alice.get("/api/reservations").statusCode()).isEqualTo(302);

        alice.login("alice", "alice-dev");
        assertThat(alice.get("/api/operator/diagnostics").statusCode()).isEqualTo(403);
        assertThat(alice.get("/api/operator/audit").statusCode()).isEqualTo(403);

        String start = LocalDate.now().plusDays(16).atTime(18, 0).toString();
        String end = LocalDate.now().plusDays(16).atTime(19, 0).toString();
        String body = """
                {"guestName":"Alice Guest","phone":"+70000000011","guestsCount":2,
                 "startTime":"%s","endTime":"%s","hallType":"MAIN"}
                """.formatted(start, end);

        assertThat(alice.post("/api/reservations", body, "application/json", null).statusCode()).isEqualTo(403);
        var created = alice.post("/api/reservations", body, "application/json", alice.token());
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(json.readTree(created.body()).has("depositBreakdown")).isFalse();
        long id = json.readTree(created.body()).path("id").asLong();
        assertThat(id).isPositive();
        assertThat(alice.get("/api/reservations/" + id).statusCode()).isEqualTo(200);

        Browser bob = new Browser();
        bob.login("bob", "bob-dev");
        assertThat(bob.get("/api/reservations").body()).doesNotContain("Alice Guest");
        assertThat(bob.get("/api/reservations/" + id).statusCode()).isEqualTo(403);
        assertThat(bob.post("/api/reservations/" + id + "/cancel", "", "application/json", bob.token())
                .statusCode()).isEqualTo(403);

        String query = json.writeValueAsString(Map.of("query",
                "query { reservation(id: \"" + id + "\") { id guestName } }"));
        var graphql = bob.post("/graphql", query, "application/json", bob.token());
        assertThat(graphql.statusCode()).isEqualTo(200);
        assertThat(graphql.body()).contains("PERMISSION_DENIED").doesNotContain("Alice Guest");

        String mutation = json.writeValueAsString(Map.of("query",
                "mutation { cancelReservation(id: \"" + id + "\") { id status } }"));
        var rejectedMutation = bob.post("/graphql", mutation, "application/json", bob.token());
        assertThat(rejectedMutation.statusCode()).isEqualTo(200);
        assertThat(rejectedMutation.body()).contains("PERMISSION_DENIED").doesNotContain("CANCELLED");
        assertThat(alice.get("/api/reservations/" + id).body()).contains("PAYMENT_PENDING");

        Browser operator = new Browser();
        operator.login("operator", "operator-dev");
        assertThat(operator.get("/api/operator/diagnostics").statusCode()).isEqualTo(200);
        when(auditClient.latest(20)).thenReturn("{\"entries\":[],\"totalEntries\":0,\"showing\":0}");
        assertThat(operator.get("/api/operator/audit").statusCode()).isEqualTo(200);
        assertThat(operator.get("/api/reservations/" + id).statusCode()).isEqualTo(200);
        assertThat(json.readTree(operator.get("/api/reservations/" + id).body())
                .path("depositBreakdown").path("explanation").asText()).contains("Базовый депозит");
        assertThat(operator.get("/api/reservations").body()).contains("Alice Guest");
    }

    @Test
    void sessionCookieIsProtectedAndOldSessionCannotBeUsedAfterLogout() throws Exception {
        Browser browser = new Browser();
        var login = browser.login("alice", "alice-dev");
        assertThat(login.headers().allValues("set-cookie").toString())
                .contains("JSESSIONID=", "HttpOnly", "SameSite=Lax");

        String oldSessionId = browser.cookie("JSESSIONID");
        assertThat(browser.get("/api/reservations").statusCode()).isEqualTo(200);
        var logout = browser.post("/logout", "", "application/x-www-form-urlencoded", browser.token());
        assertThat(logout.statusCode()).isEqualTo(302);
        assertThat(logout.headers().allValues("set-cookie").toString())
                .contains("JSESSIONID=;", "Expires=Thu, 01 Jan 1970");

        HttpClient replay = HttpClient.newHttpClient();
        var response = replay.send(HttpRequest.newBuilder(uri("/api/reservations"))
                        .header("Cookie", "JSESSIONID=" + oldSessionId).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue("location").orElseThrow()).endsWith("/login");
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private class Browser {
        private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

        HttpResponse<String> get(String path) throws Exception {
            return client.send(HttpRequest.newBuilder(uri(path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> post(String path, String body, String contentType, String token) throws Exception {
            var request = HttpRequest.newBuilder(uri(path)).header("Content-Type", contentType);
            if (token != null) {
                request.header("X-XSRF-TOKEN", token);
            }
            return client.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> login(String username, String password) throws Exception {
            String form = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                    + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
            var response = post("/login", form, "application/x-www-form-urlencoded", token());
            assertThat(response.statusCode()).isEqualTo(302);
            assertThat(response.headers().firstValue("location").orElseThrow()).endsWith("/api/tables");
            return response;
        }

        String token() throws Exception {
            var response = get("/csrf");
            assertThat(response.statusCode()).isEqualTo(200);
            return json.readTree(response.body()).path("token").asText();
        }

        String cookie(String name) {
            return cookies.getCookieStore().getCookies().stream()
                    .filter(cookie -> name.equals(cookie.getName()))
                    .findFirst().orElseThrow().getValue();
        }
    }
}
