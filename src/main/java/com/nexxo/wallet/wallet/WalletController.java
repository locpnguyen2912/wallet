// nexxo-fp: c6acc2a8
package com.nexxo.wallet.wallet;

import com.nexxo.wallet.ledger.LedgerService;
import com.nexxo.wallet.ledger.TransferView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import java.sql.Timestamp;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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
        return history(wallet(principal).id(), null, PAGE_SIZE, (long) page * PAGE_SIZE);
    }

    public record ActivityPage(List<Activity> items, UUID nextCursor) {}

    @GetMapping("/transactions/feed")
    public ActivityPage feed(Principal principal, @RequestParam(defaultValue = "10") int size,
                             @RequestParam(required = false) UUID before) {
        if (size < 1 || size > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Size must be between 1 and 50");
        }
        var rows = history(wallet(principal).id(), before, size + 1, 0);
        if (rows.size() <= size) return new ActivityPage(rows, null);
        return new ActivityPage(rows.subList(0, size), rows.get(size - 1).id());
    }

    private List<Activity> history(UUID id, UUID before, int limit, long offset) {
        var params = new MapSqlParameterSource()
                .addValue("wallet", id).addValue("limit", limit).addValue("offset", offset);
        String boundary = "";
        if (before != null) {
            var time = jdbc.queryForList("""
                    SELECT created_at FROM transfers WHERE id = ? AND (sender_id = ? OR recipient_id = ?)
                    """, Timestamp.class, before, id, id).stream().findFirst().orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid history cursor"));
            params.addValue("time", time).addValue("before", before);
            boundary = "AND (created_at, id) < (:time, :before)";
        }
        // The two disjoint scans can use the outgoing and incoming history indexes.
        return new NamedParameterJdbcTemplate(jdbc).query("""
                WITH recent AS (
                    SELECT * FROM (
                        SELECT * FROM transfers WHERE sender_id = :wallet %s
                        UNION ALL
                        SELECT * FROM transfers WHERE recipient_id = :wallet %s
                    ) both_directions
                    ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset
                )
                SELECT t.id, t.sender_id, t.recipient_id, t.amount, t.created_at,
                       s.email AS sender_email, r.email AS recipient_email
                FROM recent t
                LEFT JOIN users s ON s.id = t.sender_id
                JOIN users r ON r.id = t.recipient_id
                ORDER BY t.created_at DESC, t.id DESC
                """.formatted(boundary, boundary), params, (rs, row) -> new Activity(rs.getObject("id", UUID.class),
                rs.getObject("sender_id", UUID.class), rs.getObject("recipient_id", UUID.class),
                rs.getLong("amount"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("sender_email"), rs.getString("recipient_email")));
    }
}
