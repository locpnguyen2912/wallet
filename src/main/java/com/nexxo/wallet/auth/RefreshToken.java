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

    // Earlier releases marked retired tokens as spent. Never accept them again.
    @Column(updatable = false)
    private boolean spent;

    protected RefreshToken() {}

    RefreshToken(byte[] digest, RefreshFamily family) {
        this.digest = digest;
        this.family = family;
    }
}
