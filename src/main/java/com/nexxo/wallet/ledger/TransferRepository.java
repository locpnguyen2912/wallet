// nexxo-fp: e934772d
package com.nexxo.wallet.ledger;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface TransferRepository extends JpaRepository<Transfer, UUID> {
    Optional<Transfer> findBySenderIdAndRequestKey(UUID senderId, String requestKey);
}
