<!-- nexxo-fp: d07c06b0 -->
# Limit refresh tokens to eight hours

Codex / GPT-6

Keep the 15-minute JWT, shorten new and existing refresh grants from seven days to eight hours from login, document the idle timeout limitation and deploy to Compose and Railway.

Files changed alongside this log

src/main/java/com/nexxo/wallet/auth/RefreshTokens.java
src/test/java/com/nexxo/wallet/ledger/WalletIntegrationTest.java
src/main/resources/db/migration/V3__shorten_refresh_lifetime.sql
README.md
DESIGN.md

Maven clean verify passed 7 unit tests and 12 PostgreSQL integration tests. The integration suite checks both cookie and database expiry and reuse without extension. Running V3 on a temporary table with simulated two-hour and nine-hour logins left six hours and minus one hour respectively. The simulation was rolled back. Deployment checks follow the push.
