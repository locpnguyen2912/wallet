// nexxo-fp: 519d920c
package com.nexxo.wallet.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.Repository;

interface RefreshFamilyRepository extends Repository<RefreshFamily, UUID> {
    RefreshFamily save(RefreshFamily family);

    @Query("select u from TokenOwner u where u.email = :email")
    TokenOwner ownerByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select f from RefreshFamily f
            where f.id = (select t.family.id from RefreshToken t where t.digest = :digest)
            """)
    Optional<RefreshFamily> lockByDigest(byte[] digest);

    @Modifying(flushAutomatically = true)
    @Query("delete from RefreshFamily f where f.expiresAt <= :now")
    void deleteExpired(Instant now);
}
