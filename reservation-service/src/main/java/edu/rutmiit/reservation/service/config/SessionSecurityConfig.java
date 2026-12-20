package edu.rutmiit.reservation.service.config;

import edu.rutmiit.reservation.service.model.AppUserEntity;
import edu.rutmiit.reservation.service.repository.AppUserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

@org.springframework.context.annotation.Profile("session-auth")
@Configuration
@EnableMethodSecurity
public class SessionSecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(EndpointRequest.to("health", "prometheus")).permitAll()
                        .requestMatchers("/", "/login", "/csrf", "/error", "/graphiql", "/graphiql/**",
                                "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**",
                                "/actuator/health", "/actuator/health/**",
                                "/livez", "/readyz").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/tables", "/api/tables/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/deposits/calculate").permitAll()
                        .requestMatchers("/graphql").permitAll()
                        .requestMatchers("/api/reservations", "/api/reservations/**",
                                "/api/operator/**").authenticated()
                        .anyRequest().denyAll())
                .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()))
                .formLogin(form -> form.defaultSuccessUrl("/api/tables", true))
                .logout(logout -> logout
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("JSESSIONID", "XSRF-TOKEN"))
                .sessionManagement(session -> session
                        .sessionFixation(fixation -> fixation.migrateSession()));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(AppUserRepository users) {
        return username -> {
            AppUserEntity user = users.findByUsername(username)
                    .orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
            return User.withUsername(user.getUsername())
                    .password(user.getPasswordHash())
                    .authorities("ROLE_" + user.getRole().name())
                    .disabled(!user.isEnabled())
                    .build();
        };
    }
}
