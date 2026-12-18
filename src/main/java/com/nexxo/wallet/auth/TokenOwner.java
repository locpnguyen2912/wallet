// nexxo-fp: 54969555
package com.nexxo.wallet.auth;

import jakarta.persistence.*;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "users")
class TokenOwner {
    @Id
    private UUID id;
    private String email;

    protected TokenOwner() {}

    String email() {
        return email;
    }
}
