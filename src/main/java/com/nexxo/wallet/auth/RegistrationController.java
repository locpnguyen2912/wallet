// nexxo-fp: 88cc4c72
package com.nexxo.wallet.auth;

import com.nexxo.wallet.ledger.LedgerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class RegistrationController {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final LedgerService ledger;

    public RegistrationController(JdbcTemplate jdbc, PasswordEncoder passwords, LedgerService ledger) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.ledger = ledger;
    }

    public record Registration(
            @NotBlank @Email @Size(max = 254) @Pattern(regexp = "[^:]+") String email,
            @NotBlank @Size(min = 10, max = 100) String password) {
        public Registration {
            if (email != null) email = email.strip().toLowerCase(Locale.ROOT);
        }

        @Override
        public String toString() {
            return "Registration[redacted]";
        }
    }

    @PostMapping("/api/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void register(@Valid @RequestBody Registration request) {
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("""
                INSERT INTO users(id, email, password_hash) VALUES (?, ?, ?)
                ON CONFLICT (email) DO NOTHING
                """, id, request.email(), passwords.encode(request.password()));
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        }
        ledger.open(id);
    }
}
