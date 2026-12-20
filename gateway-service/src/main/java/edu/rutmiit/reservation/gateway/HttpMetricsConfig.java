package edu.rutmiit.reservation.gateway;

import io.micrometer.common.KeyValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;
import org.springframework.http.server.reactive.observation.ServerRequestObservationConvention;

@Configuration
public class HttpMetricsConfig {
    @Bean
    ServerRequestObservationConvention requestObservationConvention() {
        return new DefaultServerRequestObservationConvention() {
            @Override
            protected KeyValue uri(ServerRequestObservationContext context) {
                var request = context.getCarrier();
                if (request != null && request.getMethod() == HttpMethod.POST &&
                        request.getPath().pathWithinApplication().value().equals("/api/deposits/calculate")) {
                    return KeyValue.of("uri", "/api/deposits/calculate");
                }
                return super.uri(context);
            }
        };
    }
}
