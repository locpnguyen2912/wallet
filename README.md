<!-- nexxo-fp: 21fdca09 -->
# Wallet

[Open the live demo](https://wallet-production-d133a5fe.up.railway.app). Use simulated funds only. If you register, choose a unique password.

Transfer simulated US dollars between accounts and inspect a double-entry journal through a React dashboard. Each new account receives $100.00 from a demo treasury. Registration is unrestricted, so these credits must never be redeemable.

## Live demo accounts

Sign in to the [live demo](https://wallet-production-d133a5fe.up.railway.app) with either account to try the wallet without registering.

| Email | Password |
| --- | --- |
| `demo@example.com` | `Demo@123456` |
| `demo2@example.com` | `Demo@123456` |

To try a transfer, sign in with the first account and send simulated funds to the second. These accounts are public and shared. Other visitors can see transaction history and change balances. Avoid personal information. Local Docker installations require registration.

## Technology Stack

| Category | Technologies |
| --- | --- |
| Backend | Java 17, Spring Boot 3.4.5, Spring Data JPA, Hibernate |
| Frontend | React 19, TypeScript, Vite, Tailwind CSS |
| Database | PostgreSQL 16 (Docker Compose), Flyway |
| Security | Spring Security, JWT (HS256), Argon2id |
| API documentation | Swagger UI, OpenAPI 3 |
| Testing | JUnit 5, Mockito, Testcontainers, MockMvc |
| Build tools | Maven, npm |
| Containerization | Docker, Docker Compose |
| CI/CD | GitHub Actions, Railway |

## Architecture

The backend is a modular monolith organized by business domain. The React dashboard calls REST APIs secured by stateless JWT authentication. A double-entry ledger records each transfer as two equal and opposite entries. See [Architecture and trade-offs](#architecture-and-trade-offs) for the design decisions and [DESIGN.md](DESIGN.md) for diagrams.

## Run locally

Install Docker with Compose v2 and use Linux containers. From the directory containing this README run

```sh
docker compose up --build -d --wait
```

Open [Wallet](http://localhost:8080). Register two accounts with distinct email addresses and passwords of 10–100 characters. Send $12.34 from one to the other and check for balances of $87.66 and $112.34. Reloading restores the browser session. Use separate browser profiles or Chrome and Edge for two simultaneous accounts. Tabs in one profile share a cookie. Use `docker compose logs api` to investigate startup failures. Stop with `docker compose down`. PostgreSQL retains its named volume. Set `WALLET_PORT` before launch if 8080 is busy.

## API

[Swagger UI](http://localhost:8080/swagger-ui/index.html) and [OpenAPI JSON](http://localhost:8080/v3/api-docs) are exposed locally. Set the X-Wallet authorization value to `1` and paste the accessToken from POST /api/login into the Bearer authorization field for protected routes. Every /api request requires the custom header. Request bodies use JSON and money uses integer USD cents.

| Method and path | Body or query | Success |
| --- | --- | --- |
| POST /api/register | `{"email":"a@example.org","password":"example-only"}` | 201, no body |
| POST /api/login | JSON email and password | 200 with accessToken, expiresIn and refresh cookie |
| POST /api/refresh | Refresh cookie | 200 with a new access JWT only |
| POST /api/logout | No fields required | 204 revokes this login and clears the cookie |
| GET /api/wallet | — | 200 with id, email and balance |
| POST /api/transfers | `{"recipientEmail":"b@example.org","amount":1234}` and UUID Idempotency-Key header | 200 with transfer receipt |
| GET /api/transactions/feed | Optional size (1–50, default 10) and before (previous `nextCursor` string) | 200 with items and nextCursor, null at the end |
| GET /api/transactions?page=0 | Zero-based page | 200 with up to 20 newest receipts |

Receipts contain id, senderId, recipientId, amount and createdAt. History also includes senderEmail and recipientEmail for the two participants. The opening credit has a null senderEmail. The all-zero UUID identifies the treasury. For a timeout, retry with the original key, sender, recipient and amount to retrieve the same committed receipt. Generate a fresh UUID for each new payment. Failed transfers do not reserve keys.

Invalid inputs including self-transfers or amounts outside 1–100,000,000 cents yield 400. Bad credentials yield 401, missing X-Wallet yields 403 and unknown recipients yield 404. Duplicate registration, insufficient funds and conflicting reuse of a committed key yield 409.

## Architecture and trade-offs

[Architecture and sequence diagrams](DESIGN.md) explain account creation, double-entry transfers and authentication. In Compose, nginx serves the Vite build (React, TypeScript and Tailwind) and proxies same-origin API traffic. One Java 17 Spring Boot process shares one PostgreSQL 16 database across three domains. This keeps posting and registration atomic without distributed transactions.

- **auth** uses a shared AppUser entity and Spring Data JPA repository for registration, login and token ownership. It normalizes emails, hashes passwords using Argon2id and registers a user, account and grant in one transaction. Spring Security validates HS256 Bearer JWTs without an HTTP session. The `sub` claim contains the user UUID, which also identifies the customer wallet. The UI sends expectedSenderId to reject transfers from stale tabs after an account switch. Use TLS outside localhost. A mandatory custom header and no cross-origin permission protect browser writes.
- **wallet** derives the sender from the authenticated identity. It reads account and history projections through JPA with parameterized Hibernate queries. Activity loads ten rows at a time as you scroll. Spring Data JPA returns a `Slice` without counting all matches. Each signed cursor binds the last visible timestamp and transaction UUID to the authenticated wallet. Pass it back unchanged to fetch older entries in one query. If an old UUID cursor returns 400, reload the first page. Refresh returns to the newest entries. The offset endpoint remains available for older clients.
- **ledger** locks both accounts through Spring Data JPA in deterministic UUID order. At PostgreSQL READ COMMITTED the sender lock serializes competing spends. After acquiring both locks the service checks previous requests before checking funds. A sender/key uniqueness constraint adds a second guard. Only treasury can be negative.
- **Storage** uses PostgreSQL, with Flyway managing schema changes. For each transfer, a database trigger records two immutable ledger entries of equal magnitude. The sender’s entry is negative and the recipient’s is positive. The transfer, both entries and both balance updates commit or roll back together.

The wallet stores account balances for fast reads. The query below lists accounts whose stored balance differs from the sum of their ledger entries. It returns no rows when all balances match.

```sql
SELECT a.id, a.balance, coalesce(sum(e.amount), 0) AS posted
FROM accounts a LEFT JOIN entries e ON e.account_id = a.id
GROUP BY a.id HAVING a.balance <> coalesce(sum(e.amount), 0);
```

## Token lifecycle

The frontend keeps the 15-minute access JWT in memory. Login issues a random 256-bit refresh token in an HttpOnly SameSite=Strict cookie scoped to /api. Reloading or receiving a 401 on a protected route triggers a request for a new access JWT. The UI serializes cookie changes across tabs using Web Locks on localhost or HTTPS and retries a payment with its original idempotency key.

The refresh cookie stays fixed for eight hours from login. PostgreSQL stores its SHA-256 digest, user ID and expiry in `refresh_tokens`. A successful refresh leaves the cookie and original expiration unchanged. This allows concurrent requests and retries, but a copied refresh token remains usable until logout or expiry. Logout deletes only the matching row. Already-issued access JWTs remain valid for the rest of their 15-minute lifetime.

Local startup generates a temporary signing key. Restarting invalidates outstanding JWTs, and valid refresh cookies can obtain new ones. The deployment override enables Secure cookies and requires a shared signing key.

## Known limitations and future improvements

There is no idle timeout. A browser left unattended can refresh for up to eight hours from login. An access JWT issued just before the cutoff can remain valid for up to 15 more minutes. For production, consider server-side inactivity checks, refresh token rotation and additional verification for sensitive transfers.

## Development and verification

Use JDK 17, Maven 3.9, Node 22 and Docker. Run `mvn verify` for JUnit 5 and Mockito tests plus real PostgreSQL integration tests via Testcontainers. Docker needs permission to start containers and pull images. Coverage includes authentication, validation, transfers, insufficient funds, balancing, rollback, retries and racing spends. For just the isolated unit suite run `mvn -Dtest=LedgerServiceTest test`.

For separate development servers provide PostgreSQL at jdbc:postgresql://localhost:5432/wallet with user and password wallet or override DB_URL, DB_USER and DB_PASSWORD. Run `mvn spring-boot:run` and, from frontend, `npm ci` then `npm run dev`. Vite proxies /api to port 8080. GitHub Actions runs Maven verification, the frontend type check and production build, then checks Compose startup and health. Browser end-to-end automation is outside scope.

## Railway deployment

Railway builds main using railway.toml and Dockerfile.railway. Spring Boot serves the React build and API on the same origin using PORT. The demo uses one app replica and a separate PostgreSQL volume. DB_URL uses the private PostgreSQL host with a JDBC URL, and DB_USER and DB_PASSWORD reference the database service variables. HTTPS cookies are required and Swagger is disabled on this image. As in local development, the demo generates a signing key on startup. Set a stable JWT_SECRET before scaling to multiple replicas.

## Single-host deployment

On a host with a TLS reverse proxy targeting 127.0.0.1:8080, supply JWT_SECRET (32 random bytes encoded as standard Base64) and a strong DB_PASSWORD from a secret manager **before the first database initialization**. Changing the environment later does not rotate a persisted PostgreSQL password. Deploy a reviewed revision after CI passes.

```sh
docker compose -f compose.yaml -f deploy.yaml up --build -d --wait
```

The override requires the password, enables restart policies and disables public API documentation. Only nginx binds a host port. Deployment is manual. Back up the database before migrations. Real-money operation would also require, among other controls, least-privilege runtime database credentials separate from migration ownership, rate limiting, verified identities, monitoring and tested recovery.

## Human input and agent work

The requester supplied the assignment, technology choices, starter workspace and AGENTS.md rules. The requester reported a browser login issue, chose stateless access JWTs and requested a fixed eight-hour refresh cookie, and connected Railway for deployment. The coordinator scheduled six roles in overlapping waves with a maximum of three concurrent subagents. Each role records its own work and checks in [agent-log](agent-log). CI instructions describe intended checks and do not certify a passing run.

[MIT license](LICENSE.md).
