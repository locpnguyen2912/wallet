// nexxo-fp: 79625feb
package com.nexxo.wallet.auth;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "users")
class AppUser {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String email;
    @Column(name = "password_hash")
    private String passwordHash;

    protected AppUser() {}

    AppUser(String email, String passwordHash) {
        this.email = email;
        this.passwordHash = passwordHash;
    }

    UUID id() { return id; }
    String email() { return email; }
    String passwordHash() { return passwordHash; }
}
