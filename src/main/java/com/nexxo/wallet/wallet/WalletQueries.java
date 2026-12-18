// nexxo-fp: 7dfeeecf
package com.nexxo.wallet.wallet;

import com.nexxo.wallet.wallet.WalletController.Wallet;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true)
class WalletQueries {
    private final EntityManager entities;

    WalletQueries(EntityManager entities) {
        this.entities = entities;
    }

    Wallet wallet(UUID id) {
        return entities.createQuery("""
                select a.id, u.email, a.balance from Account a
                join AppUser u on u.id = a.ownerId where u.id = :id
                """, Wallet.class).setParameter("id", id).getSingleResult();
    }

    Optional<UUID> recipient(String email) {
        return entities.createQuery("select u.id from AppUser u where u.email = :email", UUID.class)
                .setParameter("email", email).getResultList().stream().findFirst();
    }
}
