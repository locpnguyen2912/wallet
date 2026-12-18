// nexxo-fp: ca8e6f3f
package com.nexxo.wallet.ledger;

import java.time.Instant;
import java.util.UUID;

public record TransferView(UUID id, UUID senderId, UUID recipientId, long amount, Instant createdAt) {}
