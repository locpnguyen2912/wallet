<!-- nexxo-fp: a8e39d53 -->
# Codex / GPT-6

Investigated reported logout between Edge and Chrome. React memory state was lost on reload. Direct cross-browser interference was not reproduced. Added per-browser server sessions, restore, logout and a stale sender check. Updated DESIGN.md, README.md, frontend/src/main.tsx, src/main/java/com/nexxo/wallet/auth/SecurityConfig.java, src/main/java/com/nexxo/wallet/wallet/WalletController.java, src/main/resources/application.properties, src/test/java/com/nexxo/wallet/ledger/WalletIntegrationTest.java and this log.

Maven verify passed 13 tests including independent MockMvc sessions and logout with PostgreSQL. Docker Compose rebuilt both images and reported healthy services. No browser automation.
