// nexxo-fp: 83f94b07
package com.nexxo.wallet.ledger;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.nexxo.wallet.auth.RefreshTokens;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.MvcResult;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.hibernate.JDBCException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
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

    @Autowired org.springframework.security.oauth2.jwt.JwtDecoder decoder;
    @Autowired MockMvc mvc;
    @Autowired LedgerService ledger;
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManager entityManager;
    @Autowired RefreshTokens refreshTokens;

    private static final String PASSWORD = "a-test-password";
    private final String sender = UUID.randomUUID() + "@example.com";
    private final String recipient = UUID.randomUUID() + "@example.com";
    private final String key = UUID.randomUUID().toString();

    private <T> T scalar(String jpql, Class<T> type, Object value) {
        return entityManager.createQuery(jpql, type).setParameter(1, value).getSingleResult();
    }

    private void mutate(String jpql, Object value) {
        transactions.executeWithoutResult(status ->
                entityManager.createQuery(jpql).setParameter(1, value).executeUpdate());
    }

    @Test
    void concurrentRegistrationCreatesOnlyOneWalletAndOpeningCredit() throws Exception {
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> attempt = () -> {
                start.await(10, SECONDS);
                return registration(sender).andReturn().getResponse().getStatus();
            };
            var one = pool.submit(attempt);
            var two = pool.submit(attempt);
            assertEquals(List.of(201, 409), List.of(one.get(20, SECONDS), two.get(20, SECONDS))
                    .stream().sorted().toList());
            UUID id = scalar("select u.id from AppUser u where u.email=?1", UUID.class, sender);
            assertEquals(10000, balance(id));
            assertEquals(1L, scalar("select count(t) from Transfer t where t.recipientId=?1", Long.class, id));
        } finally {
            pool.shutdownNow();
        }
    }

    private ResultActions registration(String email) throws Exception {
        return mvc.perform(post("/api/register").header("X-Wallet", "1").contentType("application/json")
                .content("""
                        {"email":"%s","password":"%s"}
                        """.formatted(email, PASSWORD)));
    }

    private UUID register(String email) throws Exception {
        registration(email).andExpect(status().isCreated());
        return scalar("select u.id from AppUser u where u.email=?1", UUID.class, email);
    }

    @Test
    void loginAndRefreshUseUserIdAsSubject() throws Exception {
        UUID id = register(sender);
        var initial = login(sender);
        var renewed = refresh(initial.getResponse().getCookie("wallet_refresh"))
                .andExpect(status().isOk()).andReturn();
        for (var result : List.of(initial, renewed)) {
            assertEquals(id.toString(), decoder.decode(bearer(result).substring(7)).getSubject());
        }
    }

    @Test
    void feedKeepsItsPositionAcrossDepositsAndRejectsForeignCursors() throws Exception {
        UUID a = register(sender);
        UUID b = register(recipient);
        UUID otherGrant = scalar("select t.id from Transfer t where t.recipientId=?1", UUID.class, b);
        String auth = bearer(login(sender));
        String url = "/api/transactions/feed?size=2";
        var oldest = ledger.transfer(a, b, 10, UUID.randomUUID().toString());
        var middle = ledger.transfer(b, a, 5, UUID.randomUUID().toString());
        var newest = ledger.transfer(a, b, 20, UUID.randomUUID().toString());
        var stats = entityManager.getEntityManagerFactory().unwrap(org.hibernate.SessionFactory.class).getStatistics();
        long statements = stats.getPrepareStatementCount();
        var first = mvc.perform(get(url).header("X-Wallet", "1").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(newest.id().toString()))
                .andExpect(jsonPath("$.items[1].id").value(middle.id().toString()))
                .andExpect(jsonPath("$.nextCursor").isString()).andReturn();
        assertEquals(1L, stats.getPrepareStatementCount() - statements);
        String cursor = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(first.getResponse().getContentAsString()).get("nextCursor").asText();
        mvc.perform(get(url).param("before", cursor).header("X-Wallet", "1")
                .header("Authorization", bearer(login(recipient)))).andExpect(status().isBadRequest());
        String modified = (cursor.startsWith("A") ? "B" : "A") + cursor.substring(1);
        mvc.perform(get(url).param("before", modified).header("X-Wallet", "1")
                .header("Authorization", auth)).andExpect(status().isBadRequest());
        ledger.transfer(b, a, 1, UUID.randomUUID().toString());
        statements = stats.getPrepareStatementCount();
        mvc.perform(get(url).param("before", cursor)
                .header("X-Wallet", "1").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(oldest.id().toString()))
                .andExpect(jsonPath("$.items[1].senderId").value(new UUID(0, 0).toString()))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        assertEquals(1L, stats.getPrepareStatementCount() - statements);
        for (String query : List.of("before=" + otherGrant, "size=0", "size=51")) {
            mvc.perform(get("/api/transactions/feed?" + query).header("X-Wallet", "1")
                    .header("Authorization", auth)).andExpect(status().isBadRequest());
        }
    }

    private long balance(UUID id) {
        return scalar("select a.balance from Account a where a.id=?1", Long.class, id);
    }

    private ResultActions authenticate(String email, String password) throws Exception {
        return mvc.perform(post("/api/login").header("X-Wallet", "1").contentType("application/json")
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private MvcResult login(String email) throws Exception {
        var result = authenticate(email, PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(cookie().httpOnly("wallet_refresh", true)).andReturn();
        assertNull(result.getRequest().getSession(false));
        return result;
    }

    private String bearer(MvcResult result) throws Exception {
        return "Bearer " + new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private ResultActions refresh(Cookie token) throws Exception {
        return mvc.perform(post("/api/refresh").header("X-Wallet", "1").cookie(token));
    }

    @Test
    void rolledBackLogoutLeavesRefreshTokenUsable() throws Exception {
        register(sender);
        Cookie original = login(sender).getResponse().getCookie("wallet_refresh");
        transactions.executeWithoutResult(status -> {
            refreshTokens.revoke(original.getValue());
            entityManager.flush();
            status.setRollbackOnly();
        });
        refresh(original).andExpect(status().isOk());
    }

    @Test
    void reusableRefreshTokenHasFixedExpiryAndIndependentLogout() throws Exception {
        register(sender);
        var earliestExpiry = java.time.Instant.now().plusSeconds(28_800).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var chrome = login(sender);
        var latestExpiry = java.time.Instant.now().plusSeconds(28_800);
        var edge = login(sender);
        Cookie first = chrome.getResponse().getCookie("wallet_refresh");
        Cookie other = edge.getResponse().getCookie("wallet_refresh");
        assertNotEquals(first.getValue(), other.getValue());
        mvc.perform(get("/api/wallet").cookie(first).header("X-Wallet", "1"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/refresh").cookie(first)).andExpect(status().isForbidden());
        String expiryQuery = "select t.expiresAt from RefreshToken t where t.digest = ?1";
        var hash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(first.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var expiry = scalar(expiryQuery, java.time.Instant.class, hash);
        assertFalse(expiry.isBefore(earliestExpiry));
        assertFalse(expiry.isAfter(latestExpiry));
        assertTrue(first.getMaxAge() >= 28_790 && first.getMaxAge() <= 28_800);
        var renewed = refresh(first).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie")).andReturn();
        assertNotEquals(bearer(chrome), bearer(renewed));
        refresh(first).andExpect(status().isOk()).andExpect(header().doesNotExist("Set-Cookie"));
        assertEquals(expiry, scalar(expiryQuery, java.time.Instant.class, hash));
        var active = refresh(other).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/wallet").header("Authorization", bearer(active)).header("X-Wallet", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(sender));
        Cookie last = other;
        mvc.perform(post("/api/logout").cookie(last)).andExpect(status().isForbidden());
        mvc.perform(post("/api/logout").cookie(last).header("X-Wallet", "1"))
                .andExpect(status().isNoContent()).andExpect(cookie().maxAge("wallet_refresh", 0));
        refresh(last).andExpect(status().isUnauthorized());
        refresh(first).andExpect(status().isOk());
    }

    @Test
    void concurrentRefreshKeepsOriginalCookieValid() throws Exception {
        register(sender);
        Cookie original = login(sender).getResponse().getCookie("wallet_refresh");
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> attempt = () -> {
                start.await(10, SECONDS);
                return refresh(new Cookie("wallet_refresh", original.getValue())).andReturn();
            };
            var one = pool.submit(attempt);
            var two = pool.submit(attempt);
            for (var response : List.of(one.get(20, SECONDS), two.get(20, SECONDS))) {
                assertEquals(200, response.getResponse().getStatus());
                assertNull(response.getResponse().getCookie("wallet_refresh"));
            }
            refresh(original).andExpect(status().isOk());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void logoutDeletesStoredDigest() throws Exception {
        register(sender);
        var original = login(sender).getResponse().getCookie("wallet_refresh");
        String count = "select count(t) from RefreshToken t where t.owner.email=?1";
        assertEquals(1L, scalar(count, Long.class, sender));
        mvc.perform(post("/api/logout").cookie(original).header("X-Wallet", "1"))
                .andExpect(status().isNoContent());
        assertEquals(0L, scalar(count, Long.class, sender));
        refresh(original).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredRefreshAndInvalidBearerAreRejected() throws Exception {
        register(sender);
        var result = login(sender);
        mutate("update RefreshToken t set t.expiresAt = instant where t.owner.id in "
                + "(select u.id from AppUser u where u.email=?1)", sender);
        refresh(result.getResponse().getCookie("wallet_refresh")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/wallet").header("X-Wallet", "1").header("Authorization", bearer(result) + "bad"))
                .andExpect(status().isUnauthorized());
        authenticate(sender, "wrong").andExpect(status().isUnauthorized());
    }

    private ResultActions send(String amount) throws Exception {
        return mvc.perform(post("/api/transfers").header("Authorization", bearer(login(sender)))
                .header("X-Wallet", "1").header("Idempotency-Key", key)
                .contentType("application/json").content("""
                        {"recipientEmail":"%s","amount":%s}
                        """.formatted(recipient, amount)));
    }

    @Test
    void walletRequiresHeaderAndValidCredentials() throws Exception {
        register(sender);
        assertTrue(scalar("select u.passwordHash from AppUser u where u.email=?1", String.class, sender)
                .startsWith("$argon2id$"));
        mvc.perform(get("/api/wallet").header("Authorization", bearer(login(sender)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/wallet").header("X-Wallet", "1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/wallet").header("X-Wallet", "1").with(httpBasic(sender, PASSWORD)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/wallet").header("X-Wallet", "1").header("Authorization", bearer(login(sender))))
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
        mvc.perform(get("/api/transactions").header("X-Wallet", "1").header("Authorization", bearer(login(recipient))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].senderId").value(from.toString()))
                .andExpect(jsonPath("$[0].senderEmail").value(sender))
                .andExpect(jsonPath("$[0].recipientEmail").value(recipient))
                .andExpect(jsonPath("$[1].senderEmail").doesNotExist())
                .andExpect(jsonPath("$[1].recipientEmail").value(recipient));
        mvc.perform(get("/api/transactions").header("X-Wallet", "1").header("Authorization", bearer(login(sender))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].recipientEmail").value(recipient))
                .andExpect(jsonPath("$[0].senderEmail").value(sender));
        assertEquals(List.of(-10000L, 10000L), entityManager.createQuery("""
                select e.amount from LedgerEntry e join Transfer t on e.id.transferId=t.id
                where t.senderId=?1 order by e.amount
                """, Long.class).setParameter(1, from).getResultList());
        for (String mutation : List.of("delete from LedgerEntry e where e.id.accountId=?1",
                "update Transfer t set t.amount=1L where t.senderId=?1")) {
            var failure = assertThrows(JDBCException.class, () -> mutate(mutation, from));
            assertEquals("P0001", failure.getSQLState());
        }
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
        assertEquals(0L, scalar("select count(t) from Transfer t where t.id=?1", Long.class, id));
    }

    private long countEntries(UUID id) {
        return scalar("select count(e) from LedgerEntry e where e.id.transferId=?1", Long.class, id);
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
            assertEquals(1L, scalar("select count(t) from Transfer t where t.senderId=?1", Long.class, from));
        } finally {
            pool.shutdownNow();
        }
    }
}
