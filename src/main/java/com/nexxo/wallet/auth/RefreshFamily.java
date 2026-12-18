// nexxo-fp: 70c0deb2
package com.nexxo.wallet.auth;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_families")
class RefreshFamily {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", updatable = false)
    private TokenOwner owner;

    @Column(name = "expires_at", updatable = false)
    private Instant expiresAt;
    private boolean revoked;

    protected RefreshFamily() {}

    RefreshFamily(TokenOwner owner, Instant expiresAt) {
        this.owner = owner;
        this.expiresAt = expiresAt;
    }

    boolean active() {
        return !revoked && expiresAt.isAfter(Instant.now());
    }

    void revoke() {
        revoked = true;
    }

    String email() {
        return owner.email();
    }

    Instant expiresAt() {
        return expiresAt;
    }
}
