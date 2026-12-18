// nexxo-fp: 519d920c
package com.nexxo.wallet.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.Repository;

interface RefreshFamilyRepository extends Repository<RefreshFamily, UUID> {
    RefreshFamily save(RefreshFamily family);

    @Query("""
            select f.owner.email from RefreshToken t join t.family f
            where t.digest = :digest and t.spent = false and f.revoked = false and f.expiresAt > :now
            """)
    Optional<String> activeEmail(byte[] digest, Instant now);

    @Modifying
    @Query("""
            update RefreshFamily f set f.revoked = true
            where f.id = (select t.family.id from RefreshToken t where t.digest = :digest and t.spent = false)
            """)
    void revoke(byte[] digest);

    @Modifying(flushAutomatically = true)
    @Query("delete from RefreshFamily f where f.expiresAt <= :now")
    void deleteExpired(Instant now);
}
