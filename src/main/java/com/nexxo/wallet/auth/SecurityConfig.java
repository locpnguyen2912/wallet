// nexxo-fp: a31a00c2
package com.nexxo.wallet.auth;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.*;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.oauth2.jwt.*;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.web.filter.GenericFilterBean;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwords() {
        return new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
    }

    @Bean
    UserDetailsService users(UserRepository users) {
        return username -> users.findByEmail(username.strip().toLowerCase(Locale.ROOT))
                .map(user -> User.withUsername(user.email()).password(user.passwordHash()).roles("CUSTOMER").build())
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    SecretKey signingKey(@Value("${JWT_SECRET:}") String encoded) {
        byte[] key = encoded.isBlank() ? new java.security.SecureRandom().generateSeed(32)
                : Base64.getDecoder().decode(encoded);
        if (key.length < 32) throw new IllegalArgumentException("JWT_SECRET needs at least 32 bytes");
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder encoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder decoder(SecretKey key) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(java.time.Duration.ZERO), new JwtIssuerValidator("wallet"),
                new JwtClaimValidator<java.util.List<String>>("aud", a -> a != null && a.contains("wallet-api")),
                new JwtClaimValidator<String>("sub", SecurityConfig::validUserId),
                new JwtClaimValidator<java.time.Instant>("exp", java.util.Objects::nonNull)));
        return decoder;
    }

    private static boolean validUserId(String subject) {
        if (subject == null) return false;
        try {
            UUID id = UUID.fromString(subject);
            return id.toString().equals(subject) && !id.equals(new UUID(0, 0));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static void error(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"message\":\"" + message + "\"}");
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, failure) ->
                error(response, 401, "Invalid credentials");
        // Cross-origin scripts cannot send this custom header without a successful CORS preflight.
        var api = new AntPathRequestMatcher("/api/**");
        GenericFilterBean headerCheck = new GenericFilterBean() {
            @Override
            public void doFilter(ServletRequest input, ServletResponse output, FilterChain chain)
                    throws IOException, ServletException {
                HttpServletRequest request = (HttpServletRequest) input;
                if ((api.matches(request) || request.getRequestURI().startsWith(request.getContextPath() + "/api/"))
                        && !"1".equals(request.getHeader("X-Wallet"))) {
                    error((HttpServletResponse) output, 403, "X-Wallet header required");
                    return;
                }
                chain.doFilter(input, output);
            }
        };
        return http.csrf(csrf -> csrf.disable())
                .addFilterBefore(headerCheck, LogoutFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .logout(logout -> logout.disable())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> {}).authenticationEntryPoint(unauthorized))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/register", "/api/login", "/api/refresh", "/api/logout").permitAll()
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**",
                                "/", "/index.html", "/assets/**", "/actuator/health", "/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .build();
    }
}
