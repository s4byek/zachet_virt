package edu.rutmiit.reservation.service.service;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class AuditClient {
    private static final Logger log = LoggerFactory.getLogger(AuditClient.class);
    private final OAuth2AuthorizedClientManager authorizedClients;
    private final RestClient http;
    private final AuditRetry retry;
    private final AuditProtection protection;

    public AuditClient(OAuth2AuthorizedClientManager authorizedClients, RestClient auditRestClient,
                       AuditRetry retry, AuditProtection protection) {
        this.authorizedClients = authorizedClients;
        this.http = auditRestClient;
        this.retry = retry;
        this.protection = protection;
    }

    public String latest(int limit) {
        try {
            return protection.execute(() -> {
                String token = serviceToken();
                return retry.execute(() -> readAudit(limit, token));
            });
        } catch (TimeBudget.Exhausted exhausted) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, exhausted.getMessage());
        } catch (RestClientException failure) {
            throw unavailable(failure);
        }
    }

    private String serviceToken() {
        try {
            // Токен получается или берётся из кеша один раз, до повторов GET.
            OAuth2AuthorizedClient client = authorizedClients.authorize(
                    OAuth2AuthorizeRequest.withClientRegistrationId("audit-service")
                            .principal("reservation-service").build());
            if (client == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Не удалось получить доступ к аудиту");
            }
            return client.getAccessToken().getTokenValue();
        } catch (RestClientException | OAuth2AuthorizationException failure) {
            // Сбой Keycloak влияет на ответ оператору, но не считается отказом audit-service.
            throw unavailable(failure);
        }
    }

    private String readAudit(int limit, String token) {
        String response = http.get()
                .uri(uri -> uri.path("/api/audit").queryParam("limit", limit).build())
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve().body(String.class);
        if (response == null || response.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Сервис аудита вернул пустой ответ");
        }
        return response;
    }

    private static ResponseStatusException unavailable(RuntimeException failure) {
        String result = HttpFailures.result(failure);
        log.atWarn().addKeyValue("event", "audit.unavailable").addKeyValue("outcome", result)
                .log("Не удалось прочитать журнал аудита");
        return new ResponseStatusException(result.equals("timeout") ? HttpStatus.GATEWAY_TIMEOUT
                : HttpStatus.BAD_GATEWAY, "Сервис аудита недоступен; причина: " + result);
    }
}
