// nexxo-fp: 526f9103
package com.nexxo.wallet.auth;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface RefreshTokenRepository extends Repository<RefreshToken, byte[]> {
    @Query("select t.owner.email from RefreshToken t where t.digest = :digest and t.expiresAt > :now")
    Optional<String> activeEmail(byte[] digest, Instant now);

    @Modifying
    @Query("delete from RefreshToken t where t.digest = :digest")
    void revoke(byte[] digest);

    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt <= :now")
    void deleteExpired(Instant now);
}
