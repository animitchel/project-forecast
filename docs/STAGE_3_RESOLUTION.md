# Stage 3 local resolution and settlement

Approved on 2 December 2026. Owner: Mitchel Ani. This milestone uses fictional evidence and virtual credits. Existing markets without resolution terms remain viewable and keep their existing rules, trades and positions. They are excluded from the settlement queue.

## Acceptance criteria

- New markets publish immutable primary and fallback sources and an evidence deadline after cutoff. Reviewed proposals include an archived text snapshot and rationale. Primary evidence takes precedence. Use fallback evidence only after the deadline, with an explanation of why the primary was unavailable. A no-evidence VOID after the deadline requires an explanation covering both sources. A source-confirmed void follows the published rule.
- The cutoff job releases unfilled orders before a market can be resolved. An MFA-authenticated resolver proposes an outcome. A separate reviewer publishes it and adjudicates challenges. Decisions and superseded versions remain in the audit history. Staff with positions cannot decide an outcome.
- An eligible trader can challenge the published version until 48 hours after publication. The reviewer records a reasoned decision to reject or uphold it. An upheld challenge requires a new proposal and fresh window. Final approval is explicit, occurs at or after the deadline, and requires all challenges resolved.
- YES or NO pays 100 credits per winning share and zero for losing shares. VOID pays 50 per share of either outcome. The payout plan must balance against locked collateral before payment. Each payable position is credited and redeemed in one database transaction, with a durable unique identifier. Zero-payout positions also receive a redemption record. Restart resumes remaining items. A failed reconciliation stops the batch and appears in staff monitoring.
- Verify YES, NO and VOID, deadlines and roles, dispute handling, partial progress and retry, rollback, replay, and an isolated PostgreSQL backup/restore drill. Verify a browser journey with cutoff, dispute, final approval and payouts reconciled to both portfolios.

## Implementation decisions

- Keep market publication, resolution versions, review events, challenges and settlement distinct. Serialize writes with the existing market row lock. Maintain append-only decision and payout evidence.
- Explicit final approval freezes the payout plan. The local worker processes it in bounded transactions. The UI reads progress and any reconciliation failure from PostgreSQL. Staff can investigate a blocked batch, but history is not editable through the application.
- Keep the 48-hour window server-enforced. Automated tests advance an injected test clock. The deployed artifact has no test clock or endpoint for altering time.

## Internal demo personal settlement history

The trader portfolio includes a read-only, independently paginated history of the trader's own frozen settlement items, newest item ID first. Each receipt shows its market, held outcome, final outcome and version, share quantity, planned credits, actual credited amount and redemption time in UTC. A redeemed losing position has zero credited amount; an unredeemed item has no credited amount or redemption time. Mark unredeemed items pending or blocked according to the batch; an already redeemed item remains redeemed even if another item is blocked. If reconciliation failed before a payout plan was created, there is no receipt to display; the existing market resolution view explains the failure.

Use the existing immutable payout items, final resolution, redemption records and ledger postings, with a consistent PostgreSQL read snapshot. Filter on authenticated trader and matching market audience. Use an exclusive string cursor for the bigint item identifier, at most 25 receipts per page. No new accounting, payout writes, profit estimates, or changes to release gates.

Acceptance checks cover YES, NO and VOID, losing positions with zero credits, pending and blocked items, interrupted settlement and restart/replay, account and audience isolation, page boundaries and invalid cursors. The browser journey checks winning and losing receipts against the existing journal and portfolio balances.

## Testing and recovery

- Run `./local/with-db.sh mvn verify` with the Compose database available. Run `npm run build` and `../local/with-db.sh npm test` in `web` for the browser walkthrough and regressions.
- Run `FORECAST_RESTORE_DRILL=1 ./local/with-db.sh mvn verify` for the optional local recovery drill. The test uses the Compose PostgreSQL tools to dump the isolated test schema after one of two VOID redemptions. It restores that snapshot into a fresh disposable database and checks that the first posting and the remaining collateral agree. The test also restarts the application against the original interrupted fixture and confirms that the remaining redemption finishes exactly once. No backup archive is retained.
- A reconciliation failure appears as a blocked batch in the resolution workspace. The worker does not advance a blocked batch. Preserve the evidence and ledger, investigate with read-only queries and rehearse recovery on a copy. Do not edit historical journals or retry a final decision as a new payout.

References checked 2 December 2026. [PostgreSQL backup tool](https://www.postgresql.org/docs/18/app-pgdump.html) and [PostgreSQL restore tool](https://www.postgresql.org/docs/18/app-pgrestore.html).
