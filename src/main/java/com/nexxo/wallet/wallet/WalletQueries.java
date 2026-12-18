// nexxo-fp: 7dfeeecf
package com.nexxo.wallet.wallet;

import com.nexxo.wallet.wallet.WalletController.Activity;
import com.nexxo.wallet.wallet.WalletController.Wallet;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Repository
@Transactional(readOnly = true)
class WalletQueries {
    private final EntityManager entities;

    WalletQueries(EntityManager entities) {
        this.entities = entities;
    }

    Wallet wallet(String email) {
        return entities.createQuery("""
                select a.id, u.email, a.balance from Account a
                join AppUser u on u.id = a.ownerId where u.email = :email
                """, Wallet.class).setParameter("email", email).getSingleResult();
    }

    Optional<UUID> recipient(String email) {
        return entities.createQuery("select u.id from AppUser u where u.email = :email", UUID.class)
                .setParameter("email", email).getResultList().stream().findFirst();
    }

    List<Activity> history(UUID id, UUID before, int limit, int offset) {
        var query = entities.createQuery("""
                select t.id, t.senderId, t.recipientId, t.amount, t.createdAt, s.email, r.email
                from Transfer t
                left join AppUser s on s.id = t.senderId
                join AppUser r on r.id = t.recipientId
                where (t.senderId = :wallet or t.recipientId = :wallet)
                """ + (before == null ? "" : " and (t.createdAt, t.id) < (:time, :before)")
                + " order by t.createdAt desc, t.id desc", Activity.class);
        if (before != null) {
            var time = entities.createQuery("""
                    select t.createdAt from Transfer t where t.id = :before
                    and (t.senderId = :wallet or t.recipientId = :wallet)
                    """, Instant.class).setParameter("before", before).setParameter("wallet", id)
                    .getResultList().stream().findFirst().orElseThrow(() ->
                            new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid history cursor"));
            query.setParameter("time", time).setParameter("before", before);
        }
        return query.setParameter("wallet", id).setFirstResult(offset).setMaxResults(limit).getResultList();
    }
}
