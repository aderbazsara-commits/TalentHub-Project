package com.talenthub.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.talenthub.service.TokenRevocationService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    private final SecretKey key;

    public SecurityConfig(@Value("${app.jwt.secret}") String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("app.jwt.secret doit contenir au moins 32 octets");
        }
        key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            // un jeton de renouvellement n'ouvre aucun accès
            if (!"access".equals(jwt.getClaimAsString("use"))) return List.of();
            String role = jwt.getClaimAsString("role");
            return role == null ? List.of() : List.of(new SimpleGrantedAuthority("ROLE_" + role));
        });
        return http
            .csrf(csrf -> csrf.disable()) // API sans cookies
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated()
                .requestMatchers(
                    "/api/v1/auth/login",
                    "/api/v1/auth/refresh",
                    "/api/v1/auth/logout",
                    "/api/v1/interviews/*",
                    "/api/v1/tests/*",
                    "/api/v1/job-offers/*",
                    "/api/v1/cv/parse",
                    "/api/v1/tracking",
                    "/api/v1/tracking/*",
                    "/api/v1/files/*",
                    "/api/v1/share/*",
                    "/api/v1/feed/*",
                    "/api/v1/careers/**",
                    "/careers/**",
                    "/error",
                    "/swagger-ui.html",
                    "/swagger-ui/**",
                    "/v3/api-docs/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/offers/*/applications").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/offers", "/api/v1/offers/*/questions").permitAll()
                .requestMatchers("/api/v1/platform/**").hasRole("superadmin")
                .anyRequest().hasAnyRole("recruteur", "manager", "admin", "superadmin"))
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> {
                    res.setStatus(401);
                    res.setContentType("application/json;charset=UTF-8");
                    res.getWriter().write(jsonError(401, "Authentification requise. Veuillez vous connecter.", req.getRequestURI()));
                })
                .accessDeniedHandler((req, res, ex) -> {
                    res.setStatus(403);
                    res.setContentType("application/json;charset=UTF-8");
                    res.getWriter().write(jsonError(403, "Votre rôle ne permet pas cette action", req.getRequestURI()));
                }))
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter)))
            .build();
    }

    private static String jsonError(int status, String message, String path) {
        String safePath = path == null ? "" : path.replace("\\", "\\\\").replace("\"", "\\\"");
        String safeMsg = message.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"timestamp\":\"" + java.time.Instant.now() + "\",\"status\":" + status + ",\"error\":\"" + safeMsg + "\",\"path\":\"" + safePath + "\"}";
    }

    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
    @Bean JwtEncoder jwtEncoder() { return new NimbusJwtEncoder(new ImmutableSecret<>(key)); }

    @Bean
    JwtDecoder jwtDecoder(TokenRevocationService revocation) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> notRevoked = jwt -> {
            String jti = jwt.getId();
            if (jti != null && revocation.isRevoked(jti)) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Jeton révoqué", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), notRevoked));
        return decoder;
    }
}
