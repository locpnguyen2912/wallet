// nexxo-fp: 83f94b07
package com.nexxo.wallet.ledger;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class WalletIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DB::getJdbcUrl);
        properties.add("spring.datasource.username", DB::getUsername);
        properties.add("spring.datasource.password", DB::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired LedgerService ledger;
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManager entityManager;

    private static final String PASSWORD = "a-test-password";
    private final String sender = UUID.randomUUID() + "@example.com";
    private final String recipient = UUID.randomUUID() + "@example.com";
    private final String key = UUID.randomUUID().toString();

    private UUID register(String email) throws Exception {
        mvc.perform(post("/api/register").header("X-Wallet", "1").contentType("application/json")
                .content("""
                        {"email":"%s","password":"%s"}
                        """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
        return jdbc.queryForObject("select id from users where email=?", UUID.class, email);
    }

    private long balance(UUID id) {
        return jdbc.queryForObject("select balance from accounts where id=?", Long.class, id);
    }

    private MockHttpSession login(String email) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/login").header("X-Wallet", "1")
                .param("email", email).param("password", PASSWORD))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }

    @Test
    void browserSessionsSurviveReloadAndLogoutIndependently() throws Exception {
        register(sender);
        register(recipient);
        var chrome = login(sender);
        var edge = login(recipient);
        assertNotEquals(chrome.getId(), edge.getId());
        mvc.perform(get("/api/wallet").session(chrome).header("X-Wallet", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(sender));
        mvc.perform(get("/api/wallet").session(edge).header("X-Wallet", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(recipient));
        mvc.perform(post("/api/logout").session(edge)).andExpect(status().isForbidden());
        mvc.perform(post("/api/logout").session(edge).header("X-Wallet", "1")).andExpect(status().isNoContent());
        assertTrue(edge.isInvalid());
        mvc.perform(get("/api/wallet").session(chrome).header("X-Wallet", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(sender));
    }

    private ResultActions send(String amount) throws Exception {
        return mvc.perform(post("/api/transfers").with(httpBasic(sender, PASSWORD))
                .header("X-Wallet", "1").header("Idempotency-Key", key)
                .contentType("application/json").content("""
                        {"recipientEmail":"%s","amount":%s}
                        """.formatted(recipient, amount)));
    }

    @Test
    void walletRequiresHeaderAndValidCredentials() throws Exception {
        register(sender);
        assertTrue(jdbc.queryForObject("select password_hash from users where email=?", String.class, sender)
                .startsWith("$argon2id$"));
        mvc.perform(get("/api/wallet").with(httpBasic(sender, PASSWORD))).andExpect(status().isForbidden());
        mvc.perform(get("/api/wallet").header("X-Wallet", "1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/wallet").header("X-Wallet", "1").with(httpBasic(sender, "wrong")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/wallet").header("X-Wallet", "1").with(httpBasic(sender, PASSWORD)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(10000))
                .andExpect(jsonPath("$.email").value(sender));
    }

    @Test
    void replayAfterFullSpendReturnsSameReceiptAndOneBalancedPosting() throws Exception {
        UUID from = register(sender);
        UUID to = register(recipient);
        send("1.2").andExpect(status().isBadRequest());
        send("10001").andExpect(status().isConflict());
        String receipt = send("10000").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        send("10000").andExpect(status().isOk()).andExpect(content().string(receipt));
        send("500").andExpect(status().isConflict());
        assertEquals(0, balance(from));
        assertEquals(20000, balance(to));
        mvc.perform(get("/api/transactions").header("X-Wallet", "1").with(httpBasic(recipient, PASSWORD)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].senderId").value(from.toString()));
        assertEquals(List.of(-10000L, 10000L), jdbc.queryForList("""
                select e.amount from entries e join transfers t on e.transfer_id=t.id
                where t.sender_id=? order by e.amount
                """, Long.class, from));
        assertThrows(DataAccessException.class, () -> jdbc.update("delete from entries where account_id=?", from));
        assertThrows(DataAccessException.class, () -> jdbc.update("update transfers set amount=1 where sender_id=?", from));
    }

    @Test
    void rollbackAfterFlushRevertsBothBalancesAndJournal() throws Exception {
        UUID from = register(sender);
        UUID to = register(recipient);
        UUID id = transactions.execute(status -> {
            var transfer = ledger.transfer(from, to, 80, key);
            entityManager.flush();
            assertEquals(9920, balance(from));
            assertEquals(2, countEntries(transfer.id()));
            status.setRollbackOnly();
            return transfer.id();
        });
        assertEquals(10000, balance(from));
        assertEquals(10000, balance(to));
        assertEquals(0, countEntries(id));
        assertEquals(0L, jdbc.queryForObject("select count(*) from transfers where id=?", Long.class, id));
    }

    private long countEntries(UUID id) {
        return jdbc.queryForObject("select count(*) from entries where transfer_id=?", Long.class, id);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentSpendsDebitOnlyOnce(boolean replay) throws Exception {
        UUID from = register(sender);
        UUID to = register(recipient);
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var attempts = List.of(key, replay ? key : UUID.randomUUID().toString()).stream()
                    .map(token -> pool.submit(() -> {
                        start.await(10, SECONDS);
                        try {
                            return ledger.transfer(from, to, 7000, token).id();
                        } catch (ResponseStatusException ex) {
                            assertEquals(409, ex.getStatusCode().value());
                            return null;
                        }
                    })).toList();
            UUID first = attempts.get(0).get(20, SECONDS);
            UUID second = attempts.get(1).get(20, SECONDS);
            if (replay) {
                assertNotNull(first);
                assertEquals(first, second);
            } else {
                assertTrue((first == null) ^ (second == null));
            }
            assertEquals(3000, balance(from));
            assertEquals(17000, balance(to));
            assertEquals(1L, jdbc.queryForObject("select count(*) from transfers where sender_id=?", Long.class, from));
        } finally {
            pool.shutdownNow();
        }
    }
}
