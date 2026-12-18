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

    public Optional<Grant> rotate(String raw) {
        if (raw == null) return Optional.empty();
        byte[] hash = digest(raw);
        return families.lockByDigest(hash).filter(RefreshFamily::active).flatMap(family -> {
            // Read spent only after acquiring the family lock, including after a concurrent rotation.
            var token = entities.find(RefreshToken.class, hash);
            if (!token.consume()) {
                family.revoke();
                // Return normally so revocation commits before the HTTP 401.
                return Optional.empty();
            }
            // Hibernate normally inserts before updating. Free the unique active slot first.
            entities.flush();
            return Optional.of(issue(family));
        });
    }

    public void revoke(String raw) {
        if (raw != null) families.lockByDigest(digest(raw)).ifPresent(RefreshFamily::revoke);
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
