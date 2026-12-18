// nexxo-fp: 510031c8
package com.nexxo.wallet.ledger;

import jakarta.persistence.*;
import java.io.Serializable;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

// The posting trigger is the only writer.
@Entity
@Immutable
@Table(name = "entries")
class LedgerEntry {
    @Embeddable
    record Key(UUID transferId, UUID accountId) implements Serializable {}

    @EmbeddedId
    private Key id;
    private long amount;

    protected LedgerEntry() {}
}
