// nexxo-fp: c6acc2a8
package com.nexxo.wallet.wallet;

import com.nexxo.wallet.ledger.LedgerService;
import com.nexxo.wallet.ledger.TransferView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class WalletController {
    private static final int PAGE_SIZE = 20;
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;

    public WalletController(JdbcTemplate jdbc, LedgerService ledger) {
        this.jdbc = jdbc;
        this.ledger = ledger;
    }

    public record Wallet(UUID id, String email, long balance) {}

    public record TransferRequest(
            UUID expectedSenderId,
            @NotBlank @Email @Size(max = 254) String recipientEmail,
            @Positive @Max(100_000_000) long amount) {
        public TransferRequest {
            if (recipientEmail != null) recipientEmail = recipientEmail.strip().toLowerCase(Locale.ROOT);
        }
    }

    @GetMapping("/wallet")
    public Wallet wallet(Principal principal) {
        return jdbc.queryForObject("""
                SELECT a.id, u.email, a.balance FROM accounts a
                JOIN users u ON u.id = a.owner_id WHERE u.email = ?
                """, (rs, row) -> new Wallet(rs.getObject("id", UUID.class),
                rs.getString("email"), rs.getLong("balance")), principal.getName());
    }

    @PostMapping("/transfers")
    public TransferView transfer(Principal principal, @RequestHeader("Idempotency-Key") String key,
                                 @Valid @RequestBody TransferRequest request) {
        if (!key.matches("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a UUID");
        }
        UUID sender = wallet(principal).id();
        if (request.expectedSenderId() != null && !sender.equals(request.expectedSenderId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Account changed. Reload before sending.");
        }
        UUID recipient = jdbc.queryForList("SELECT id FROM users WHERE email = ?", UUID.class,
                request.recipientEmail()).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipient not found"));
        return ledger.transfer(sender, recipient, request.amount(), key.toLowerCase(Locale.ROOT));
    }

    public record Activity(UUID id, UUID senderId, UUID recipientId, long amount, Instant createdAt,
                           String senderEmail, String recipientEmail) {}

    @GetMapping("/transactions")
    public List<Activity> transactions(Principal principal, @RequestParam(defaultValue = "0") int page) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be nonnegative");
        }
        UUID id = wallet(principal).id();
        return jdbc.query("""
                SELECT t.id, t.sender_id, t.recipient_id, t.amount, t.created_at,
                       s.email AS sender_email, r.email AS recipient_email
                FROM transfers t
                LEFT JOIN users s ON s.id = t.sender_id
                JOIN users r ON r.id = t.recipient_id
                WHERE sender_id = ? OR recipient_id = ?
                ORDER BY t.created_at DESC, t.id DESC LIMIT ? OFFSET ?
                """, (rs, row) -> new Activity(rs.getObject("id", UUID.class),
                rs.getObject("sender_id", UUID.class), rs.getObject("recipient_id", UUID.class),
                rs.getLong("amount"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("sender_email"), rs.getString("recipient_email")),
                id, id, PAGE_SIZE, (long) page * PAGE_SIZE);
    }
}
