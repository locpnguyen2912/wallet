<!-- nexxo-fp: 9c264174 -->
# Remove the historical token conversion

Codex / GPT-6

The requester chose to clear the Railway wallet data and omit the conversion migration. Preserve local wallet data and the eight-hour login policy.

Files changed alongside this log

- Removed src/main/resources/db/migration/V3__shorten_refresh_lifetime.sql
- Removed the conversion note in README.md

With only V1 and V2, Maven clean verify passed 7 unit and 12 PostgreSQL integration tests. The Docker API image built successfully. Checked the applied V3 checksum locally and the production deployment before release. Railway reset and verification follow the push.
