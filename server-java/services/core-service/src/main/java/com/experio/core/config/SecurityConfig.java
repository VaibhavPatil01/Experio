package com.experio.core.config;

import com.experio.core.auth.AccessTokenService;
import com.experio.core.common.web.SecurityProblemHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            JwtAuthenticationConverter jwtAuthenticationConverter,
                                            JsonMapper jsonMapper) throws Exception {
        SecurityProblemHandler problemHandler = new SecurityProblemHandler(jsonMapper);

        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST,
                                "/api/*/auth/register",
                                "/api/*/auth/login",
                                "/api/*/auth/refresh",
                                "/api/*/auth/logout",
                                "/api/*/auth/verify-email",
                                "/api/*/auth/resend-verification",
                                "/api/*/auth/forgot-password",
                                "/api/*/auth/reset-password").permitAll()
                        // Browser redirects of "Sign in with Google/GitHub": no token exists yet
                        .requestMatchers(HttpMethod.GET, "/api/*/auth/oauth/*", "/api/*/auth/oauth/*/callback").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/*/auth/jwks").permitAll()
                        // Reading posts is public; a valid token (if sent) still identifies the viewer
                        .requestMatchers(HttpMethod.GET, "/api/*/posts/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/*/comments/**").permitAll()
                        // Rules are checked in order: "me" must be claimed before the public "*" pattern
                        .requestMatchers("/api/*/users/me/**").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/*/users/*/profile").permitAll()
                        // People search and the company / role lists: public, like the post feed
                        .requestMatchers(HttpMethod.GET, "/api/*/users", "/api/*/companies", "/api/*/companies/top", "/api/*/roles").permitAll()
                        // Operations endpoints. In containers they live on the management port (9000), which is never
                        // published: only Docker health checks and Prometheus, inside the network, can reach them
                        .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated()
                )
                // Missing token / insufficient rights detected by the authorization filter
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                // Invalid / expired / forged token detected by the bearer token filter
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler));

        return http.build();
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName(AccessTokenService.ROLES_CLAIM);
        authoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return converter;
    }

}
