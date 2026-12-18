// nexxo-fp: 88cc4c72
package com.nexxo.wallet.auth;

import com.nexxo.wallet.ledger.LedgerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Locale;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class RegistrationController {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final LedgerService ledger;

    public RegistrationController(UserRepository users, PasswordEncoder passwords, LedgerService ledger) {
        this.users = users;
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
        var user = new AppUser(request.email(), passwords.encode(request.password()));
        try {
            // The unique index arbitrates simultaneous registrations.
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && "users_email_key".equals(violation.getConstraintName())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
            }
            throw ex;
        }
        ledger.open(user.id());
    }
}
