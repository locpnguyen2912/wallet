<!-- nexxo-fp: 21fdca09 -->
# Wallet

Transfer simulated US dollars between accounts and inspect a double-entry journal through a React dashboard. Each new account receives $100.00 from a demo treasury. Registration is unrestricted, so these credits must never be redeemable.

## Run locally

Install Docker with Compose v2 and use Linux containers. From the directory containing this README run

```sh
docker compose up --build -d --wait
```

Open [Wallet](http://localhost:8080). Register two accounts with distinct email addresses and passwords of 10–100 characters. Send $12.34 from one to the other and check for balances of $87.66 and $112.34. Reloading restores the browser session. Use separate browser profiles or Chrome and Edge for two simultaneous accounts. Tabs in one profile share a cookie. Use `docker compose logs api` to investigate startup failures. Stop with `docker compose down`. PostgreSQL retains its named volume. Set `WALLET_PORT` before launch if 8080 is busy.

## API

[Swagger UI](http://localhost:8080/swagger-ui/index.html) and [OpenAPI JSON](http://localhost:8080/v3/api-docs) are exposed locally. Set the X-Wallet authorization value to `1` and supply HTTP Basic credentials for protected routes. Every /api request requires the custom header. Except for form login, request bodies use JSON and money uses integer USD cents.

| Method and path | Body or query | Success |
| --- | --- | --- |
| POST /api/register | `{"email":"a@example.org","password":"example-only"}` | 201, no body |
| POST /api/login | Form-encoded email and password | 204 with session cookie |
| POST /api/logout | No fields required | 204 invalidates the current session |
| GET /api/wallet | — | 200 with id, email and balance |
| POST /api/transfers | `{"recipientEmail":"b@example.org","amount":1234}` and UUID Idempotency-Key header | 200 with transfer receipt |
| GET /api/transactions?page=0 | Zero-based page | 200 with up to 20 newest receipts |

Receipts contain id, senderId, recipientId, amount and createdAt. The all-zero UUID identifies the treasury. For a timeout, retry with the original key, sender, recipient and amount to retrieve the same committed receipt. Generate a fresh UUID for each new payment. Failed transfers do not reserve keys.

Invalid inputs including self-transfers or amounts outside 1–100,000,000 cents yield 400. Bad credentials yield 401, missing X-Wallet yields 403 and unknown recipients yield 404. Duplicate registration, insufficient funds and conflicting reuse of a committed key yield 409.

## Architecture and trade-offs

[Design and ownership](DESIGN.md) records the pre-implementation contracts. Nginx serves the Vite build (React, TypeScript and Tailwind) and proxies same-origin API traffic. One Java 17 Spring Boot process shares one PostgreSQL 16 database across three domains. This keeps posting and registration atomic without distributed transactions.

- **auth** normalizes emails, hashes passwords using Argon2id and registers a user, account and grant in one transaction. Spring Security accepts Basic authentication for API clients. Browser login creates a server-side session using an HttpOnly, SameSite=Strict cookie. Sessions expire after 30 minutes of inactivity or an API restart. The UI sends expectedSenderId to reject transfers from stale tabs after an account switch. Use TLS outside localhost. A mandatory custom header and no cross-origin permission protect browser writes.
- **wallet** derives the sender from the authenticated identity. It reads account and history projections with parameterized JDBC queries. Offset pagination is simple but concurrent activity can shift items between pages.
- **ledger** locks both accounts through Spring Data JPA in deterministic UUID order. At PostgreSQL READ COMMITTED the sender lock serializes competing spends. After acquiring both locks the service checks previous requests before checking funds. A sender/key uniqueness constraint adds a second guard. Only treasury can be negative.
- **Storage** uses Flyway migrations. A transfer insert triggers paired negative and positive entries of equal magnitude. Triggers block rewrites and truncation. JPA balance updates and JDBC journal inserts commit together or roll back together. Stored balances make reads inexpensive but depend on all writes going through the ledger. Reconcile with the query below, which should return no rows. Privileged database administrators can bypass triggers.

```sql
SELECT a.id, a.balance, coalesce(sum(e.amount), 0) AS posted
FROM accounts a LEFT JOIN entries e ON e.account_id = a.id
GROUP BY a.id HAVING a.balance <> coalesce(sum(e.amount), 0);
```

## Development and verification

Use JDK 17, Maven 3.9, Node 22 and Docker. Run `mvn verify` for JUnit 5 and Mockito tests plus real PostgreSQL integration tests via Testcontainers. Docker needs permission to start containers and pull images. Coverage includes authentication, validation, transfers, insufficient funds, balancing, rollback, retries and racing spends. For just the isolated unit suite run `mvn -Dtest=LedgerServiceTest test`.

For separate development servers provide PostgreSQL at jdbc:postgresql://localhost:5432/wallet with user and password wallet or override DB_URL, DB_USER and DB_PASSWORD. Run `mvn spring-boot:run` and, from frontend, `npm ci` then `npm run dev`. Vite proxies /api to port 8080. GitHub Actions runs Maven verification, the frontend type check and production build, then checks Compose startup and health. Browser end-to-end automation is outside scope.

## Single-host deployment

On a host with a TLS reverse proxy targeting 127.0.0.1:8080, supply a strong DB_PASSWORD from a secret manager **before the first database initialization**. Changing the environment later does not rotate a persisted PostgreSQL password. Deploy a reviewed revision after CI passes.

```sh
docker compose -f compose.yaml -f deploy.yaml up --build -d --wait
```

The override requires the password, enables restart policies and disables public API documentation. Only nginx binds a host port. Deployment is manual. No external host or credentials were provided. Back up the database before migrations. Real-money operation would also require, among other controls, least-privilege runtime database credentials separate from migration ownership, rate limiting, verified identities, monitoring and tested recovery.

## Human input and agent work

The requester supplied the assignment, technology choices, starter workspace and AGENTS.md rules. No manual implementation edits or deployment actions by a human were reported to the operations agent. The coordinator scheduled six roles in overlapping waves with a maximum of three concurrent subagents. Each role records its own work and checks in [agent-log](agent-log). CI instructions describe intended checks and do not certify a passing run.

[MIT license](LICENSE.md).
