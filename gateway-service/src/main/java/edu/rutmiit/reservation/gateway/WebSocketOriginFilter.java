package edu.rutmiit.reservation.gateway;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Set;

@Component
@Order(0)
public class WebSocketOriginFilter implements WebFilter {
    private static final Set<String> ALLOWED_ORIGINS = Set.of("http://localhost:8088", "http://localhost:18088", "http://localhost:37481", "http://localhost:38671");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (exchange.getRequest().getPath().value().equals("/ws/notifications")) {
            List<String> origins = exchange.getRequest().getHeaders().getOrDefault("Origin", List.of());
            if (origins.size() != 1 || !ALLOWED_ORIGINS.contains(origins.getFirst())) {
                exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
                return exchange.getResponse().setComplete();
            }
        }
        return chain.filter(exchange);
    }
}
