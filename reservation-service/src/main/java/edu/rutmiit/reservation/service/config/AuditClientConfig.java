package edu.rutmiit.reservation.service.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.web.client.RestClient;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;

import java.time.Duration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

@Configuration
@EnableConfigurationProperties({AuditSettings.class, AuditProtectionSettings.class})
public class AuditClientConfig {

    @Bean(destroyMethod = "close")
    CloseableHttpClient auditHttpClient(AuditSettings settings) {
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofMilliseconds(settings.connectTimeout().toMillis())).build())
                .build();
        return HttpClients.custom().setConnectionManager(connections)
                .disableAutomaticRetries().disableRedirectHandling().build();
    }

    @Bean
    RestClient auditRestClient(RestClient.Builder builder, CloseableHttpClient auditHttpClient,
                               AuditSettings settings) {
        var factory = new HttpComponentsClientHttpRequestFactory(auditHttpClient);
        factory.setConnectionRequestTimeout(settings.poolTimeout());
        factory.setReadTimeout(settings.readTimeout());
        return builder.baseUrl(settings.url()).requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    String requestId = org.slf4j.MDC.get("requestId");
                    if (requestId != null) request.getHeaders().set("X-Request-ID", requestId);
                    return execution.execute(request, body);
                }).build();
    }

    @Bean
    OAuth2AuthorizedClientManager authorizedClientManager(ClientRegistrationRepository registrations,
                                                          OAuth2AuthorizedClientService clients,
                                                          CloseableHttpClient auditHttpClient) {
        var factory = new HttpComponentsClientHttpRequestFactory(auditHttpClient);
        factory.setConnectionRequestTimeout(Duration.ofMillis(100));
        factory.setReadTimeout(Duration.ofMillis(500));
        var tokenClient = new RestClientClientCredentialsTokenResponseClient();
        tokenClient.setRestClient(RestClient.builder().requestFactory(factory)
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new FormHttpMessageConverter());
                    converters.add(new OAuth2AccessTokenResponseHttpMessageConverter());
                })
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler()).build());
        OAuth2AuthorizedClientProvider provider = OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(config -> config.accessTokenResponseClient(tokenClient))
                .build();
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(provider);
        return manager;
    }
}
