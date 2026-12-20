package edu.rutmiit.reservation.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;

import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;

class HttpMetricsConfigTest {
    @Test
    void labelsDepositPreviewEvenWhenGatewayHasNoControllerPattern() {
        var response = new MockServerHttpResponse();
        response.setStatusCode(HttpStatus.OK);
        var context = new ServerRequestObservationContext(
                MockServerHttpRequest.post("/api/deposits/calculate").build(), response, new HashMap<>());
        var tags = new HttpMetricsConfig().requestObservationConvention().getLowCardinalityKeyValues(context);
        assertThat(tags.stream().filter(tag -> tag.getKey().equals("uri")).map(tag -> tag.getValue()).toList())
                .containsExactly("/api/deposits/calculate");
    }

    @Test
    void keepsTheFrameworkPatternInsteadOfPuttingReservationIdsIntoLabels() {
        var context = new ServerRequestObservationContext(
                MockServerHttpRequest.get("/api/reservations/12345").build(),
                new MockServerHttpResponse(), new HashMap<>());
        context.setPathPattern("/api/reservations/{id}");
        var tags = new HttpMetricsConfig().requestObservationConvention().getLowCardinalityKeyValues(context);
        assertThat(tags.stream().filter(tag -> tag.getKey().equals("uri")).map(tag -> tag.getValue()).toList())
                .containsExactly("/api/reservations/{id}");
    }
}
