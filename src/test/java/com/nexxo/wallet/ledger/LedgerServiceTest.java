// nexxo-fp: 2990feb6
package com.nexxo.wallet.ledger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class LedgerServiceTest {
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LedgerService ledger = new LedgerService(accounts, jdbc);
    private final UUID sender = new UUID(0, 2);
    private final UUID recipient = new UUID(0, 1);
    private final String key = UUID.randomUUID().toString();

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE, -1, 0, 100_000_001, Long.MAX_VALUE})
    void invalidAmountsDoNotTakeLocks(long amount) {
        var error = assertThrows(ResponseStatusException.class,
                () -> ledger.transfer(sender, recipient, amount, key));
        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(accounts, jdbc);
    }

    @Test
    void spendingLastCentLocksByIdAndConservesMoney() {
        Account from = new Account(sender, 105);
        Account to = new Account(recipient, 3);
        when(accounts.lock(sender)).thenReturn(Optional.of(from));
        when(accounts.lock(recipient)).thenReturn(Optional.of(to));
        ledger.transfer(sender, recipient, 105, key);
        var order = inOrder(accounts);
        order.verify(accounts).lock(recipient);
        order.verify(accounts).lock(sender);
        assertEquals(0, from.balance());
        assertEquals(108, to.balance());
    }

    @Test
    void insufficientFundsLeaveBothAccountsUnchanged() {
        Account from = new Account(sender, 105);
        Account to = new Account(recipient, 3);
        when(accounts.lock(sender)).thenReturn(Optional.of(from));
        when(accounts.lock(recipient)).thenReturn(Optional.of(to));
        var error = assertThrows(ResponseStatusException.class,
                () -> ledger.transfer(sender, recipient, 106, key));
        assertEquals(409, error.getStatusCode().value());
        assertEquals(105, from.balance());
        assertEquals(3, to.balance());
    }
}
