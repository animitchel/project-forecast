# Stage 2 virtual trading experience

Scope approved on 2 December 2026 for one branch with three reviewable increments. Mitchel Ani is the technical and product/operations owner. This is a local simulation with fictional accounts and markets, free test credits, and zero trading fees.

## Acceptance criteria

1. **Browser trading.** Alice and Bob can sign in separately, mint or merge 100-credit pairs, submit owned limit orders, see a partial fill, cancel the remainder, and observe the resulting credits, reserves, and positions. The API enforces session identity, trader eligibility, ownership, CSRF protection, idempotency, and the server UTC cutoff. A network retry uses the original key and payload.
2. **Discovery and portfolio.** Users can filter all four fictional market categories, inspect rules, evidence source, cutoff, depth and recent trade information, and preview integer cost and fees before submitting. The portfolio shows available and reserved credits, positions, open orders, fills and paginated journal history. Both portfolios reconcile with PostgreSQL.
3. **Staff market tools.** Two distinct staff identities use generated local passwords and authenticator-app MFA. An author creates a draft, and a separate reviewer reviews and opens it. Each successful transition is audited. Unpublished markets are hidden from traders and cannot receive trading commands. The rules and cutoff of an opened market are immutable. There are no resolution or payment actions.

## Internal demo order history

Portfolio shows the 25 most recently submitted orders that are filled or cancelled, including orders cancelled at cutoff. Each row shows the original quantity, the total filled as maker or taker, and the quantity cancelled. Traders see only their own orders in their market audience. Open orders and cancellation remain in the existing view. The history reads existing order and fill records without changing matching, balances or settlement.

Acceptance checks cover a fully filled order, a partially filled order followed by cancellation, a cutoff cancellation with no fills, and isolation between accounts and market audiences.

## Internal demo order preview

Before submission, a buy order shows the maximum debit, the available credit balance, and the unsettled exposure for the requested quantity. Where a market has published resolution terms, show payout and net change for winning, losing and VOID outcomes assuming every requested share fills at the limit price and is held through final settlement. Partial fills scale these amounts to the filled quantity, and price improvement changes the actual cost. Legacy markets without published settlement terms show no hypothetical payout.

A sell order shows the available shares for the selected outcome and the minimum proceeds if the entire order fills at the limit. Net gain on a sale needs acquisition cost history and is outside this preview. Invalid quantities, insufficient snapshot balances or shares, unavailable portfolio reads, market closure and rehearsal trading pauses disable submission in the browser. The server remains authoritative for current eligibility, inventory, reserves and execution.

Acceptance checks cover both outcomes, full-fill scenarios, positive and negative VOID net changes, invalid inputs, insufficient or reserved inventory, and the legacy-market behavior.

## Decisions

- Serve React and TypeScript via a loopback Vite development server that proxies same-origin API requests to the loopback Spring Boot API. Retain the standalone Stage 1 CLI. Poll read snapshots and refresh immediately after a mutation. Redis and live streams can be revisited when usage warrants them.
- Use Spring Security session authentication and CSRF protection. Generate local fixtures once, hash passwords in PostgreSQL, and store the setup handoff in an ignored owner-only local file. Use distinct trader, author, and reviewer roles. Require a time-based one-time password for staff and atomically consume its time step.
- Keep all market and credit writes in PostgreSQL. Reuse the Stage 1 trading transaction and market lock. Resolve cutoff against the server clock and release reserves with an idempotent maintenance task. Read portfolio and book snapshots consistently within one database transaction.
- Keep the public pilot and real-money gates in [regulatory compliance](REGULATORY_COMPLIANCE.md). Settlement and disputes remain Stage 3.

The first browser release uses read polling, four pre-seeded identities and POSIX owner-only setup permissions. The local cutoff worker can take one polling interval to release orders after cutoff, while the trade transaction rejects new entry as soon as the cutoff passes. The portfolio includes the 25 newest fills and cursor-based credit history. Each draft carries an immutable rule version, so corrections to its rule text use a new draft for review.

References checked 2 December 2026. [Spring Security form login](https://docs.spring.io/spring-security/reference/7.0/servlet/authentication/passwords/form.html), [Spring Security CSRF](https://docs.spring.io/spring-security/reference/7.0/servlet/exploits/csrf.html), [RFC 6238 TOTP](https://www.rfc-editor.org/rfc/rfc6238), [Java OTP API](https://jchambers.github.io/java-otp/apidocs/latest/com/eatthepath/otp/TimeBasedOneTimePasswordGenerator.html), and [Vite requirements](https://vite.dev/guide/).
