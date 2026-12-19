package com.mani.sheltertrust.security;

import com.mani.sheltertrust.repositories.AppUsersRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.transaction.TransactionException;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.io.IOException;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {
    private static final String ADMIN = "ADMIN";
    static final String PASSWORD_CHANGE_REQUIRED = "PASSWORD_CHANGE_REQUIRED";
    private static final String WORKER = "OUTREACH_WORKER";
    private static final String COORDINATOR = "COORDINATOR";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtService tokens, AppUsersRepository users,
                                    SecurityApiErrors errors,
                                    @Value("${sheltertrust.security.allowed-origins}") String origins,
                                    @Value("${springdoc.api-docs.enabled}") boolean swagger) throws Exception {
        return http
                .cors(AbstractHttpConfigurer::disable)
                .addFilterAt(corsFilter(origins, errors), CorsFilter.class)
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(handling -> handling.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                            .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                            .requestMatchers(HttpMethod.HEAD, "/api/auth/me").authenticated()
                            .requestMatchers(HttpMethod.POST, "/api/auth/password").authenticated();
                    if (swagger) {
                        String[] docs = {"/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml",
                                "/swagger-ui.html", "/swagger-ui/**"};
                        auth.requestMatchers(HttpMethod.GET, docs).permitAll()
                                .requestMatchers(HttpMethod.HEAD, docs).permitAll();
                    }
                    auth.requestMatchers("/api/admin", "/api/admin/**").hasRole(ADMIN)
                            .requestMatchers(HttpMethod.POST, "/api/locations/geocode", "/api/locations/reverse-geocode")
                            .hasAnyRole(WORKER, COORDINATOR, ADMIN)
                            .requestMatchers(HttpMethod.POST, "/api/shelters").denyAll()
                            .requestMatchers(HttpMethod.GET, "/api/shelters").hasRole(WORKER)
                            .requestMatchers(HttpMethod.HEAD, "/api/shelters").hasRole(WORKER)
                            .requestMatchers("/api/assistance-requests", "/api/assistance-requests/**",
                                    "/api/allocation-plans/**").hasRole(WORKER)
                            .requestMatchers("/api/shelters", "/api/shelters/**", "/api/coordinator/**",
                                    "/api/allocations/**", "/api/resource-transfers/**").hasRole(COORDINATOR)
                            .anyRequest().denyAll();
                })
                .oauth2ResourceServer(server -> server.authenticationEntryPoint(errors).accessDeniedHandler(errors)
                        .jwt(jwt -> jwt.decoder(tokens.decoder()).jwtAuthenticationConverter(token -> {
                            UUID userId = UUID.fromString(token.getSubject());
                            try {
                                var state = users.findAuthenticationState(userId)
                                        .orElseThrow(() -> new InvalidBearerTokenException("Invalid token subject"));
                                if (state.getCredentialVersion() != JwtService.credentialVersion(token)) {
                                    throw new InvalidBearerTokenException("Credentials have changed");
                                }
                                String authority = state.getPasswordChangeRequired()
                                        ? PASSWORD_CHANGE_REQUIRED : "ROLE_" + state.getRole().name();
                                return new JwtAuthenticationToken(token,
                                        List.of(new SimpleGrantedAuthority(authority)), userId.toString());
                            } catch (DataAccessException | TransactionException unavailable) {
                                throw new RoleLookupUnavailable(unavailable);
                            }
                        })))
                .build();
    }

    static final class RoleLookupUnavailable extends AuthenticationException {
        RoleLookupUnavailable(RuntimeException cause) {
            super("Authentication is temporarily unavailable", cause);
        }
    }

    private static CorsFilter corsFilter(String origins, SecurityApiErrors errors) {
        var configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim)
                .filter(origin -> !origin.isEmpty()).map(SecurityConfig::validateOrigin).toList());
        configuration.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(600L);

        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        var filter = new CorsFilter(source);
        filter.setCorsProcessor((config, request, response) -> new DefaultCorsProcessor() {
            @Override
            protected void rejectRequest(ServerHttpResponse rejected) throws IOException {
                errors.rejectOrigin(request, response);
            }
        }.processRequest(config, request, response));
        return filter;
    }

    private static String validateOrigin(String value) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("FRONTEND_ALLOWED_ORIGINS must contain concrete HTTP(S) origins");
        }
        if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !uri.getRawPath().isEmpty()) {
            throw new IllegalStateException("FRONTEND_ALLOWED_ORIGINS must contain concrete HTTP(S) origins");
        }
        return value;
    }
}
