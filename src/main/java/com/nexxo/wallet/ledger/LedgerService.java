// nexxo-fp: ec596df2
package com.nexxo.wallet.ledger;

import static org.springframework.http.HttpStatus.*;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class LedgerService {
    private static final UUID TREASURY = new UUID(0, 0);
    private static final RowMapper<TransferView> VIEW = (row, index) -> new TransferView(
            row.getObject("id", UUID.class), row.getObject("sender_id", UUID.class),
            row.getObject("recipient_id", UUID.class), row.getLong("amount"),
            row.getTimestamp("created_at").toInstant());

    private final AccountRepository accounts;
    private final JdbcTemplate jdbc;

    public LedgerService(AccountRepository accounts, JdbcTemplate jdbc) {
        this.accounts = accounts;
        this.jdbc = jdbc;
    }

    public void open(UUID userId) {
        jdbc.update("insert into accounts(id, owner_id) values (?, ?)", userId, userId);
        post(TREASURY, userId, 10_000, userId.toString());
    }

    public TransferView transfer(UUID sender, UUID recipient, long amount, String key) {
        if (amount <= 0 || amount > 100_000_000) {
            throw new ResponseStatusException(BAD_REQUEST, "Amount must be between 1 and 100000000 cents");
        }
        if (sender == null || recipient == null || sender.equals(recipient)
                || TREASURY.equals(sender) || TREASURY.equals(recipient)) {
            throw new ResponseStatusException(BAD_REQUEST, "Select two distinct customer accounts");
        }
        try {
            if (key == null || !UUID.fromString(key).toString().equalsIgnoreCase(key)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(BAD_REQUEST, "Idempotency-Key must be a UUID");
        }
        return post(sender, recipient, amount, key.toLowerCase(java.util.Locale.ROOT));
    }

    private TransferView post(UUID sender, UUID recipient, long amount, String key) {
        // The same lock order also covers simultaneous transfers in opposite directions.
        boolean senderFirst = sender.compareTo(recipient) < 0;
        Account first = lock(senderFirst ? sender : recipient);
        Account second = lock(senderFirst ? recipient : sender);
        Account source = senderFirst ? first : second;
        Account destination = senderFirst ? second : first;

        // At READ COMMITTED the previous holder's transfer is visible after its lock releases.
        var previous = jdbc.query("select * from transfers where sender_id = ? and request_key = ?",
                VIEW, sender, key);
        if (!previous.isEmpty()) {
            var original = previous.get(0);
            if (!original.recipientId().equals(recipient) || original.amount() != amount) {
                throw new ResponseStatusException(CONFLICT, "Idempotency key already used for another transfer");
            }
            return original;
        }

        if (!TREASURY.equals(sender) && source.balance() < amount) {
            throw new ResponseStatusException(CONFLICT, "Insufficient balance");
        }
        source.adjust(-amount);
        destination.adjust(amount);
        // JPA dirty checking and JDBC share the transaction and connection.
        return jdbc.queryForObject("""
                insert into transfers(id, sender_id, recipient_id, amount, request_key)
                values (?, ?, ?, ?, ?) returning *
                """, VIEW, UUID.randomUUID(), sender, recipient, amount, key);
    }

    private Account lock(UUID id) {
        return accounts.lock(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Account not found"));
    }
}
