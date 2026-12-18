// nexxo-fp: 1c826fd2
package com.nexxo.wallet.auth;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class RefreshTokens {
    private final RefreshTokenRepository tokens;
    private final UserRepository users;
    private final EntityManager entities;
    private final SecureRandom random = new SecureRandom();

    RefreshTokens(RefreshTokenRepository tokens, UserRepository users, EntityManager entities) {
        this.users = users;
        this.tokens = tokens;
        this.entities = entities;
    }

    record Grant(String email, String raw, Instant expiry) {
        public String toString() { return "Grant[redacted]"; }
    }

    public Grant start(String email, String old) {
        Instant now = Instant.now();
        tokens.deleteExpired(now);
        revoke(old);
        var owner = users.findByEmail(email).orElseThrow();
        Instant expiry = now.plus(Duration.ofHours(8));
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        entities.persist(new RefreshToken(digest(raw), owner, expiry));
        return new Grant(owner.email(), raw, expiry);
    }

    @Transactional(readOnly = true)
    public Optional<String> authenticate(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        return tokens.activeEmail(digest(raw), Instant.now());
    }

    public void revoke(String raw) {
        if (raw != null) tokens.revoke(digest(raw));
    }

    private byte[] digest(String raw) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
