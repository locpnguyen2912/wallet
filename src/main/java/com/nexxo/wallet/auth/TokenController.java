// nexxo-fp: 8e93d755
package com.nexxo.wallet.auth;

import java.time.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.authentication.*;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class TokenController {
    private final AuthenticationManager manager;
    private final RefreshTokens tokens;
    private final JwtEncoder encoder;
    private final boolean secure;

    TokenController(AuthenticationManager manager, RefreshTokens tokens, JwtEncoder encoder,
                    @Value("${wallet.secure-cookie}") boolean secure) {
        this.manager = manager;
        this.tokens = tokens;
        this.encoder = encoder;
        this.secure = secure;
    }

    public record Login(@NotBlank @Size(max=254) String email, @NotBlank @Size(max=100) String password) {
        public String toString() { return "Login[redacted]"; }
    }

    public record Access(String accessToken, int expiresIn) {}

    @PostMapping("/login")
    ResponseEntity<Access> login(@Valid @RequestBody Login login,
            @CookieValue(name="wallet_refresh", required=false) String old) {
        try {
            var user = manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                    login.email(), login.password()));
            var grant = tokens.start(user.getName(), old);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.SET_COOKIE, cookie(grant.raw(), Duration.between(Instant.now(), grant.expiry())))
                    .body(issue(grant.userId()));
        } catch (AuthenticationException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
    }

    @PostMapping("/refresh")
    ResponseEntity<Access> refresh(@CookieValue(name="wallet_refresh", required=false) String raw) {
        return tokens.authenticate(raw)
                .map(userId -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(issue(userId)))
                .orElseGet(() -> ResponseEntity.status(401)
                        .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build());
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name="wallet_refresh", required=false) String raw) {
        tokens.revoke(raw);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    private Access issue(UUID userId) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("wallet").audience(List.of("wallet-api"))
                .subject(userId.toString()).id(UUID.randomUUID().toString())
                .issuedAt(now).expiresAt(now.plusSeconds(900)).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String access = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new Access(access, 900);
    }

    private String cookie(String raw, Duration life) {
        return ResponseCookie.from("wallet_refresh", raw).path("/api").httpOnly(true)
                .sameSite("Strict").secure(secure).maxAge(life).build().toString();
    }
}
