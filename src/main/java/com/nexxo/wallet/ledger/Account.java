// nexxo-fp: f3150485
package com.nexxo.wallet.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "accounts")
class Account {
    @Id
    private UUID id;

    @Column(name = "owner_id", updatable = false)
    private UUID ownerId;

    private long balance;

    protected Account() {}

    Account(UUID id, long balance) {
        this.id = id;
        this.ownerId = id;
        this.balance = balance;
    }

    long balance() {
        return balance;
    }

    void adjust(long delta) {
        balance = Math.addExact(balance, delta);
    }
}
