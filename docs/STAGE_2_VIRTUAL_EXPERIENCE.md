# Stage 2 virtual trading experience

Scope approved for one branch with three reviewable increments. Mitchel Ani is the technical and product/operations owner. This is a local simulation with fictional accounts and markets, free test credits, and zero trading fees.

## Acceptance criteria

1. **Browser trading.** Alice and Bob can sign in separately, mint or merge 100-credit pairs, submit owned limit orders, see a partial fill, cancel the remainder, and observe the resulting credits, reserves, and positions. The API enforces session identity, trader eligibility, ownership, CSRF protection, idempotency, and the server UTC cutoff. A network retry uses the original key and payload.
2. **Discovery and portfolio.** Users can filter all four fictional market categories, inspect rules, evidence source, cutoff, depth and recent trade information, and preview integer cost and fees before submitting. The portfolio shows available and reserved credits, positions, open orders, fills and paginated journal history. Both portfolios reconcile with PostgreSQL.
3. **Staff market tools.** Two distinct staff identities use generated local passwords and authenticator-app MFA. An author creates a draft, and a separate reviewer reviews and opens it. Each successful transition is audited. Unpublished markets are hidden from traders and cannot receive trading commands. The rules and cutoff of an opened market are immutable. There are no resolution or payment actions.

## Decisions

- Serve React and TypeScript via a loopback Vite development server that proxies same-origin API requests to the loopback Spring Boot API. Retain the standalone Stage 1 CLI. Poll read snapshots and refresh immediately after a mutation. Redis and live streams can be revisited when usage warrants them.
- Use Spring Security session authentication and CSRF protection. Generate local fixtures once, hash passwords in PostgreSQL, and store the setup handoff in an ignored owner-only local file. Use distinct trader, author, and reviewer roles. Require a time-based one-time password for staff and atomically consume its time step.
- Keep all market and credit writes in PostgreSQL. Reuse the Stage 1 trading transaction and market lock. Resolve cutoff against the server clock and release reserves with an idempotent maintenance task. Read portfolio and book snapshots consistently within one database transaction.
- Keep the public pilot and real-money gates in [regulatory compliance](REGULATORY_COMPLIANCE.md). Settlement and disputes remain Stage 3.
