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
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class WalletController {
    private static final int PAGE_SIZE = 20;
    private final WalletQueries queries;
    private final LedgerService ledger;

    private final ActivityRepository activities;
    private final FeedCursor cursors;

    WalletController(WalletQueries queries, LedgerService ledger, ActivityRepository activities, FeedCursor cursors) {
        this.activities = activities;
        this.cursors = cursors;
        this.queries = queries;
        this.ledger = ledger;
    }

    public record Wallet(UUID id, String email, Long balance) {}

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
        return queries.wallet(UUID.fromString(principal.getName()));
    }

    @PostMapping("/transfers")
    public TransferView transfer(Principal principal, @RequestHeader("Idempotency-Key") String key,
                                 @Valid @RequestBody TransferRequest request) {
        if (!key.matches("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a UUID");
        }
        UUID sender = UUID.fromString(principal.getName());
        if (request.expectedSenderId() != null && !sender.equals(request.expectedSenderId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Account changed. Reload before sending.");
        }
        UUID recipient = queries.recipient(request.recipientEmail()).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipient not found"));
        return ledger.transfer(sender, recipient, request.amount(), key.toLowerCase(Locale.ROOT));
    }

    public record Activity(UUID id, UUID senderId, UUID recipientId, Long amount, Instant createdAt,
                           String senderEmail, String recipientEmail) {}

    @GetMapping("/transactions")
    public List<Activity> transactions(Principal principal, @RequestParam(defaultValue = "0") int page) {
        if (page < 0 || page > Integer.MAX_VALUE / PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page out of range");
        }
        return activities.history(UUID.fromString(principal.getName()), PageRequest.of(page, PAGE_SIZE)).getContent();
    }

    public record ActivityPage(List<Activity> items, String nextCursor) {}

    @GetMapping("/transactions/feed")
    public ActivityPage feed(Principal principal, @RequestParam(defaultValue = "10") int size,
                             @RequestParam(required = false) String before) {
        if (size < 1 || size > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Size must be between 1 and 50");
        }
        UUID wallet = UUID.fromString(principal.getName());
        var page = PageRequest.of(0, size);
        var position = before == null ? null : cursors.decode(wallet, before);
        var slice = position == null ? activities.history(wallet, page)
                : activities.olderThan(wallet, position.createdAt(), position.transactionId(), page);
        var items = slice.getContent();
        return new ActivityPage(items, slice.hasNext() ? cursors.encode(wallet, items.get(items.size() - 1)) : null);
    }
}
