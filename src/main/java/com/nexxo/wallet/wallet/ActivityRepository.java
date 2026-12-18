// nexxo-fp: c3a7ac59
package com.nexxo.wallet.wallet;

import com.nexxo.wallet.ledger.Transfer;
import com.nexxo.wallet.wallet.WalletController.Activity;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ActivityRepository extends Repository<Transfer, UUID> {
    String HISTORY = """
            select new com.nexxo.wallet.wallet.WalletController$Activity(
                t.id, t.senderId, t.recipientId, t.amount, t.createdAt, s.email, r.email)
            from Transfer t
            left join AppUser s on s.id = t.senderId
            join AppUser r on r.id = t.recipientId
            where (t.senderId = :wallet or t.recipientId = :wallet)
            """;
    String ORDER = " order by t.createdAt desc, t.id desc";

    @Query(HISTORY + ORDER)
    Slice<Activity> history(UUID wallet, Pageable pageable);

    @Query(HISTORY + " and (t.createdAt, t.id) < (:time, :id)" + ORDER)
    Slice<Activity> olderThan(UUID wallet, Instant time, UUID id, Pageable pageable);
}
