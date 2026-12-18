<!-- nexxo-fp: 0d8aecf0 -->
# Local IntelliJ database access

Codex / GPT-6

Updated compose.yaml and added this log to expose PostgreSQL only on 127.0.0.1:5432 for IntelliJ. Validated Compose, recreated the database container with its existing volume, confirmed the loopback binding and PostgreSQL protocol response from Windows, and checked database and user via psql inside the healthy container.
