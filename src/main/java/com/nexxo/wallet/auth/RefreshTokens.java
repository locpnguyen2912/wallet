// nexxo-fp: 1c826fd2
package com.nexxo.wallet.auth;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class RefreshTokens {
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    RefreshTokens(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record Grant(String email, String raw, Instant expiry) {
        public String toString() { return "Grant[redacted]"; }
    }

    public Grant start(String email, String old) {
        revoke(old);
        jdbc.update("delete from refresh_families where expires_at <= now()");
        UUID family = UUID.randomUUID();
        Instant expiry = Instant.now().plus(Duration.ofDays(7));
        jdbc.update("""
                insert into refresh_families(id,user_id,expires_at)
                select ?,id,? from users where email=?
                """, family, java.sql.Timestamp.from(expiry), email);
        return issue(family, email, expiry);
    }

    public Optional<Grant> rotate(String raw) {
        if (raw == null) return Optional.empty();
        var hash = digest(raw);
        // Serialize every generation of this login, including logout and replay.
        var families = jdbc.query("""
                select f.id, u.email, f.expires_at from refresh_families f
                join refresh_tokens t on t.family_id=f.id join users u on u.id=f.user_id
                where t.digest=? and not f.revoked and f.expires_at > now() for update of f
                """, (rs, i) -> new Family(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getTimestamp(3).toInstant()), hash);
        if (families.isEmpty()) return Optional.empty();
        var family = families.get(0);
        if (jdbc.update("update refresh_tokens set spent=true where digest=? and not spent", hash) == 0) {
            jdbc.update("update refresh_families set revoked=true where id=?", family.id());
            // Return normally so the revocation commits before the HTTP 401.
            return Optional.empty();
        }
        return Optional.of(issue(family.id(), family.email(), family.expiry()));
    }

    private record Family(UUID id, String email, Instant expiry) {}

    public void revoke(String raw) {
        if (raw != null) jdbc.update("""
                update refresh_families set revoked=true
                where id=(select family_id from refresh_tokens where digest=?)
                """, digest(raw));
    }

    private Grant issue(UUID family, String email, Instant expiry) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("insert into refresh_tokens(digest,family_id) values (?,?)", digest(raw), family);
        return new Grant(email, raw, expiry);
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
