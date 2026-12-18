// nexxo-fp: a31a00c2
package com.nexxo.wallet.auth;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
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
    UserDetailsService users(JdbcTemplate jdbc) {
        return username -> jdbc.query("SELECT email, password_hash FROM users WHERE email = ?",
                (rs, row) -> User.withUsername(rs.getString("email"))
                        .password(rs.getString("password_hash")).roles("CUSTOMER").build(),
                username.strip().toLowerCase(Locale.ROOT))
                .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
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
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .requestCache(cache -> cache.disable())
                .formLogin(login -> login.loginProcessingUrl("/api/login")
                        .usernameParameter("email")
                        .successHandler((req, res, auth) -> res.setStatus(204))
                        .failureHandler((req, res, failure) -> error(res, 401, "Invalid credentials")))
                .logout(logout -> logout.logoutRequestMatcher(new AntPathRequestMatcher("/api/logout", "POST"))
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
                .httpBasic(basic -> basic.authenticationEntryPoint(unauthorized))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/register", "/api/login").permitAll()
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**",
                                "/actuator/health", "/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .build();
    }
}
