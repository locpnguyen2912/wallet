// nexxo-fp: ce28917e
package com.nexxo.wallet.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "refresh_tokens")
class RefreshToken {
    @Id
    private byte[] digest;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", updatable = false)
    private AppUser owner;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected RefreshToken() {}

    RefreshToken(byte[] digest, AppUser owner, Instant expiresAt) {
        this.digest = digest;
        this.owner = owner;
        this.expiresAt = expiresAt;
    }
}
