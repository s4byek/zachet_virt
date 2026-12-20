package edu.rutmiit.reservation.apicontract.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;


@OpenAPIDefinition(
        info = @Info(
                title = "Restaurant Reservation API",
                version = "1.0.0",
                description = """
                        REST API для бронирования столиков в ресторане с динамическим депозитом.
                        """
        ),
        servers = {
                @Server(url = "http://localhost:8080", description = "Local development")
        })
@SecurityScheme(
        name = RestaurantApiContractConfig.SECURITY_SCHEME_SESSION,
        type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.COOKIE,
        paramName = "JSESSIONID",
        description = "Сессия после входа через /login. Для изменяющих запросов нужен CSRF-токен из /csrf."
)
public final class RestaurantApiContractConfig {

    public static final String SECURITY_SCHEME_SESSION = "sessionAuth";

    private RestaurantApiContractConfig() {
    }
}
