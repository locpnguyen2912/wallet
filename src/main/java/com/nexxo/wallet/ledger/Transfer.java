// nexxo-fp: 25a1f48f
package com.nexxo.wallet.ledger;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Generated;

@Entity
@Table(name = "transfers")
public class Transfer {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID senderId;
    @Column(updatable = false)
    private UUID recipientId;
    @Column(updatable = false)
    private long amount;
    @Column(updatable = false)
    private String requestKey;

    // Read PostgreSQL's clock_timestamp() so retries return the exact original receipt.
    @Generated
    @Column(updatable = false)
    private Instant createdAt;

    protected Transfer() {}

    Transfer(UUID senderId, UUID recipientId, long amount, String requestKey) {
        this.senderId = senderId;
        this.recipientId = recipientId;
        this.amount = amount;
        this.requestKey = requestKey;
    }

    TransferView receipt() {
        return new TransferView(id, senderId, recipientId, amount, createdAt);
    }
}
