<!-- nexxo-fp: 6131f3ea -->
# Simplify refresh token storage

Tool and model: Codex / GPT-6

The requester approved clearing both local Docker and Railway production wallet data. Replace the family model with one row per login, keep the seven-day lifetime and delete the matching digest at logout.

Changed files plus this log

M	DESIGN.md
M	README.md
D	src/main/java/com/nexxo/wallet/auth/RefreshFamily.java
D	src/main/java/com/nexxo/wallet/auth/RefreshFamilyRepository.java
M	src/main/java/com/nexxo/wallet/auth/RefreshToken.java
A	src/main/java/com/nexxo/wallet/auth/RefreshTokenRepository.java
M	src/main/java/com/nexxo/wallet/auth/RefreshTokens.java
M	src/main/resources/db/migration/V2__refresh_tokens.sql
M	src/test/java/com/nexxo/wallet/ledger/WalletIntegrationTest.java

Checks before deployment

Maven clean verify passed all 19 tests including 12 PostgreSQL integration tests. Docker Flyway applied V1 and V2 to an empty schema after a one-time reset guarded by both old checksums. SQL confirmed zero users, transfers, entries and tokens, a zero treasury balance, no family table and only digest, user_id and expires_at in refresh_tokens. Production verification follows deployment.
