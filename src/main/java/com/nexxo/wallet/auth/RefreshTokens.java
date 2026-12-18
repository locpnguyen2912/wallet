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
    private final RefreshFamilyRepository families;
    private final UserRepository users;
    private final EntityManager entities;
    private final SecureRandom random = new SecureRandom();

    RefreshTokens(RefreshFamilyRepository families, UserRepository users, EntityManager entities) {
        this.users = users;
        this.families = families;
        this.entities = entities;
    }

    record Grant(String email, String raw, Instant expiry) {
        public String toString() { return "Grant[redacted]"; }
    }

    public Grant start(String email, String old) {
        Instant now = Instant.now();
        families.deleteExpired(now);
        revoke(old);
        var owner = users.findByEmail(email).orElseThrow();
        return issue(families.save(new RefreshFamily(owner, now.plus(Duration.ofDays(7)))));
    }

    @Transactional(readOnly = true)
    public Optional<String> authenticate(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        return families.activeEmail(digest(raw), Instant.now());
    }

    public void revoke(String raw) {
        if (raw != null) families.revoke(digest(raw));
    }

    private Grant issue(RefreshFamily family) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        entities.persist(new RefreshToken(digest(raw), family));
        return new Grant(family.email(), raw, family.expiresAt());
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
