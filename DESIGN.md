<!-- nexxo-fp: a8edd210 -->
# Wallet architecture

The wallet moves simulated USD between registered users. One Spring Boot application owns the write path and one PostgreSQL database holds both balances and the journal. A payment succeeds only when both balances, the transfer and its two entries commit together.

[System overview](#system-overview) · [Data model](#data-model) · [Money transfer](#money-transfer) · [Authentication](#authentication) · [History](#history) · [Ownership](#ownership)

## System overview

```mermaid
flowchart TD
    UI["React wallet in the browser"]
    subgraph API["Spring Boot modular monolith"]
        Security["Spring Security"]
        Auth["auth — registration and tokens"]
        Wallet["wallet — transfers and activity"]
        Ledger["ledger — posting and account locks"]
        Security --> Auth
        Security --> Wallet
        Auth -->|Opening credit| Ledger
        Wallet -->|Payment| Ledger
    end
    DB[("PostgreSQL")]
    UI -->|Same-origin JSON requests| Security
    Auth -->|Users and refresh tokens| DB
    Wallet -->|Read projections| DB
    Ledger -->|Balances and transfers| DB
```

**Why one process?** Registration and transfer posting both span multiple tables. In-process calls let Spring propagate a single transaction across modules. The trade-off is that the modules deploy together. Wallet queries also depend on the user and ledger schemas.

**Where the UI runs.** In [Docker Compose](compose.yaml), nginx serves the Vite build and proxies the API. On [Railway](Dockerfile.railway), Spring Boot serves the bundled assets and the API over one public HTTPS origin. Both layouts let the browser use a same-origin refresh cookie.

The [README](README.md#api) covers setup, endpoints, payloads and HTTP status codes. The diagrams below focus on transaction boundaries and failure cases.

## Data model

```mermaid
erDiagram
    USERS |o--o| ACCOUNTS : owns
    ACCOUNTS ||--o{ TRANSFERS : sends
    ACCOUNTS ||--o{ TRANSFERS : receives
    TRANSFERS ||--|{ ENTRIES : posts
    ACCOUNTS ||--o{ ENTRIES : records
    USERS ||--o{ REFRESH_TOKENS : owns
```

| Table | What must stay true |
| --- | --- |
| `users` | Email is trimmed, lowercased and unique. Only the Argon2id password hash is stored. |
| `accounts` | A customer account shares its owner's UUID and cannot go negative. The ownerless treasury uses the all-zero UUID. |
| `transfers` | Each transfer has two distinct accounts and a positive amount. The pair `(sender_id, request_key)` is unique. |
| `entries` | Each transfer has exactly two entries with opposite signs. The primary key is `(transfer_id, account_id)`. |
| `refresh_tokens` | Each login stores a SHA-256 digest as its primary key, the user ID and a fixed eight-hour expiry. Logout deletes that row. |

The [ledger migration](src/main/resources/db/migration/V1__ledger.sql) defines the constraints and triggers. The [refresh migration](src/main/resources/db/migration/V2__refresh_tokens.sql) defines token storage. Flyway applies both before the application serves requests.

### Opening a wallet

[RegistrationController](src/main/java/com/nexxo/wallet/auth/RegistrationController.java) validates the email and password (10–100 characters), saves the user and calls `LedgerService.open` in the same transaction. A duplicate email returns HTTP 409. If posting fails, the user and wallet roll back as well.

Each new customer receives 10,000 cents from the demo treasury. Only the treasury can have a negative balance. Its debit offsets the customer's credit, so registration preserves a zero sum across all accounts.

## Money transfer

Suppose Alice sends Bob **$12.34**. The UI splits dollars and cents and submits `amount: 1234` with a new UUID in `Idempotency-Key`. The API accepts 1 to 100,000,000 integer cents per payment. Java uses `long` and PostgreSQL uses `bigint`.

```mermaid
sequenceDiagram
    participant UI as React
    participant API as WalletController
    participant L as LedgerService
    participant DB as PostgreSQL
    UI->>API: POST /api/transfers with key K
    API->>API: Resolve sender from JWT and recipient by email
    API->>L: transfer(Alice, Bob, 1234, K)
    Note over L,DB: Begin transaction at READ COMMITTED
    L->>DB: Lock both accounts in UUID order
    L->>DB: Look up Alice's transfer with key K
    alt Same key and same payment
        L-->>API: Return original receipt without posting
    else Same key but different recipient or amount
        L-->>API: Roll back and return 409
    else Insufficient funds
        L-->>API: Roll back and return 409
    else New payment with sufficient funds
        L->>L: Adjust both managed account balances
        L->>DB: Flush the transfer and account changes
        DB->>DB: Insert trigger posts two entries
        Note over L,DB: Commit together or roll back on failure
        L-->>API: Return committed receipt
    end
    API-->>UI: HTTP 200 with receipt or HTTP 409 for conflict
```

The sequence starts after authentication and request validation. The database trigger runs as part of the transfer insert. Spring releases both row locks when the transaction ends, including on a replay.

| Account | Before (cents) | Journal entry | After (cents) |
| --- | ---: | ---: | ---: |
| Alice | 10,000 | −1,234 | 8,766 |
| Bob | 10,000 | +1,234 | 11,234 |
| **Total** | **20,000** | **0** | **20,000** |

### What happens when requests overlap?

- **Two payments compete for one balance.** [LedgerService](src/main/java/com/nexxo/wallet/ledger/LedgerService.java) takes [pessimistic write locks](src/main/java/com/nexxo/wallet/ledger/AccountRepository.java) in the same UUID order even for opposite directions. A competing payment waits and then checks the newly committed balance. This reduces deadlock risk but limits throughput on busy accounts.
- **The response is lost after commit.** Retry with the same sender, key, recipient and amount. The lookup runs under lock **before** the funds check. Even if the first payment emptied the wallet, the retry returns its original receipt. A rolled-back payment leaves no key behind.
- **A write fails.** PostgreSQL rolls back the balance changes, transfer and entries. Triggers reject updates, deletes and truncation on the journal tables. Fast balance reads depend on every posting going through the ledger. The [reconciliation query](README.md#architecture-and-trade-offs) detects drift.

## Authentication

Every API request requires `X-Wallet: 1`. The browser keeps the 15-minute HS256 access JWT in memory. Protected endpoints use its verified user UUID (`sub`) as the sender identity. The optional `expectedSenderId` only checks for an account switch in a stale tab.

```mermaid
sequenceDiagram
    participant UI as Browser
    participant API as TokenController
    participant R as RefreshTokens
    participant DB as PostgreSQL
    UI->>API: POST /api/login with email and password
    API->>API: Authenticate through Spring Security and Argon2id
    API->>R: Start an eight-hour login
    R->>DB: Store digest, user ID and expiry
    API-->>UI: Access JWT and HttpOnly refresh cookie
    Note over UI,API: Reload or expired access JWT
    UI->>API: POST /api/refresh with cookie
    API->>R: Validate the existing cookie
    R->>DB: Look up digest, expiry and revocation
    alt Valid login
        API-->>UI: New 15-minute access JWT only
    else Missing, expired or revoked
        API-->>UI: 401 and clear cookie
    end
    UI->>API: POST /api/logout
    API->>R: Revoke this login
    R->>DB: Delete row by digest
    API-->>UI: 204 and clear cookie
```

[RefreshTokens](src/main/java/com/nexxo/wallet/auth/RefreshTokens.java) creates one random 256-bit token at login. Successful refreshes are read-only. They never replace the cookie or extend the eight-hour window. Separate browsers can log out independently.

**Trade-off.** Concurrent refreshes and retries can reuse the same cookie. Anyone who obtains a copy can also reuse it until logout or expiry. Only a hash is stored in PostgreSQL. The cookie uses HttpOnly and SameSite=Strict, with Secure enabled on Railway. Logout blocks renewal immediately, while issued access JWTs remain valid until expiry.

## History

[ActivityRepository](src/main/java/com/nexxo/wallet/wallet/ActivityRepository.java) reads the authenticated wallet's incoming and outgoing transfers through JPA. The feed orders by `created_at DESC, id DESC` so equal timestamps have a deterministic order.

1. React requests `GET /api/transactions/feed?size=10`. Spring Data uses `PageRequest.of(0, size)` and fetches up to 11 rows for a `Slice` of ten. The cursor sets the boundary so the offset stays zero.
2. If more exist, the server encodes the last row's full-precision `createdAt` and transaction UUID in `nextCursor`. An HMAC covers the payload and wallet UUID. Near the bottom, React appends the next page using `before=<nextCursor>`.
3. The server verifies the signature against the authenticated wallet and selects strictly older rows in one query. Invalid or foreign cursors return HTTP 400. New payments appear at the top after Refresh. A null cursor stops loading.

The legacy `/api/transactions?page=0` endpoint returns up to 20 rows per page. Both endpoints expose participant emails only for transactions involving the caller.

## Ownership

The initial work was divided into six roles across two waves, with up to three subagents running concurrently. The coordinator defined the contracts, integrated the modules and ran verification. This document reflects subsequent changes recorded in the [task logs](agent-log/).

| Role | Responsibility |
| --- | --- |
| Ledger | Account locking, immutable postings and the ledger schema |
| Authentication | Registration, password checks and Spring Security |
| Wallet | Balance, transfer API and history |
| Frontend | React dashboard, payment form and activity |
| Tests | [Mockito unit tests](src/test/java/com/nexxo/wallet/ledger/LedgerServiceTest.java) and [PostgreSQL integration tests](src/test/java/com/nexxo/wallet/ledger/WalletIntegrationTest.java) |
| Operations | Docker, CI, deployment, README and license |
