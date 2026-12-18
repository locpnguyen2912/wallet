// nexxo-fp: ce28917e
package com.nexxo.wallet.auth;

import jakarta.persistence.*;

@Entity
@Table(name = "refresh_tokens")
class RefreshToken {
    @Id
    private byte[] digest;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "family_id", updatable = false)
    private RefreshFamily family;

    private boolean spent;

    protected RefreshToken() {}

    RefreshToken(byte[] digest, RefreshFamily family) {
        this.digest = digest;
        this.family = family;
    }

    boolean consume() {
        if (spent) return false;
        spent = true;
        return true;
    }
}
