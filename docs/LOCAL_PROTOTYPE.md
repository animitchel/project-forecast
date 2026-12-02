# Local virtual-credit trading prototype

Scope approved on 2 December 2026. Mitchel Ani owns the technical and product/operations work for this prototype. Legal/compliance and finance appointments are open.

## Requirements and acceptance

- Run a reproducible command-line demo with fictional markets in all four categories and two eligible fixture accounts. Each account receives a one-time 1,000-credit simulation allocation with a balanced issuance entry. The demo has no HTTP listener, registration, payment, peer credit transfer or redemption interface.
- Mint or merge whole YES/NO pairs against 100 integer credits per pair before the market cutoff. Reserve owned shares for sells and credits for buys. Use zero fees and integer prices of 1–99 credits. Limit each command to 1,000,000 shares, use checked arithmetic, and reject commands that exceed available assets.
- Trade only on the same outcome book at resting price, with best price and then durable acceptance sequence as priority. Partial fills preserve priority. Reject a command if it would execute against the same fixture owner. Release price improvement and all unused reservations on cancel or close.
- Reject new mint, merge and order commands at the authoritative UTC cutoff. Close at or after cutoff through an idempotent local maintenance command that cancels outstanding orders atomically. A local demo runner is intentionally short-lived, so there is no background worker.
- Commit accepted command history, reservations, fills, positions and credit postings together. A repeated actor/market/operation/key returns the original result for identical inputs and rejects changed inputs. Reconcile projections to the journal, open reservations and per-market share backing. Replay accepted commands against identical fixtures and clock inputs.
- Exercise PostgreSQL concurrency, duplicate requests, rollback, failure recovery and replay. Settlement and disputes belong to Stage 3, so this milestone ends with collateral still locked on closed markets.

## Design decisions

Accepted for the local prototype only. Owner for both records is Mitchel Ani. Evidence is the confirmed milestone scope, the repository inspection (planning files only before work started), and the upstream runtime references below.

**ADR 001 — Build and run a local modular monolith.** Use Java 25, Maven, Spring Boot 4.0, Flyway and PostgreSQL 18, with Docker Compose for the development database. A CLI and its in-process services exercise the domain without a network-facing trading API. A web UI and a cache add no value to the first acceptance run. An in-memory database would miss PostgreSQL locking and migration behavior. Revisit the interface and auxiliary services in Stage 2. Upstream references checked 2 December 2026: [Spring Boot 4.0 requirements](https://docs.spring.io/spring-boot/4.0/system-requirements.html) and [PostgreSQL support policy](https://www.postgresql.org/support/versioning/).

**ADR 002 — Use a PostgreSQL transaction as the market writer.** Take the market row lock first, then trader rows in a consistent ID order, including counterparties whose resting orders can cross. A per-market command sequence supplies order priority and the account row lock coordinates spending across markets. Every virtual-credit posting is a paired debit and credit of the same positive amount, with an append-only journal and checked projections. PostgreSQL makes an interrupted writer release its locks and roll back unfinished work. This is simpler than a separate writer process with fencing and an event broker. Revisit lock contention, execution recovery and cross-system audit needs before a public pilot.
