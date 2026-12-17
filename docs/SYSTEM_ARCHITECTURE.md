# System architecture

Status: target design. The [Stage 1 prototype](LOCAL_PROTOTYPE.md) implements PostgreSQL-backed virtual trading through a local command-line runner and in-process services. The [Stage 2 local exchange](STAGE_2_VIRTUAL_EXPERIENCE.md) adds a session-authenticated API, browser read polling, portfolio and rule views, and staff-controlled market publication. Closing uses the same trading transaction in both local modes.

[Stage 3](STAGE_3_RESOLUTION.md) adds append-only evidence and review records and a local settlement worker. A versioned payout plan and immutable redemptions let the worker reconcile and resume after restart while keeping PostgreSQL authoritative.

[Stage 4 readiness](STAGE_4_PILOT_READINESS.md) adds a loopback synthetic cohort with hashed invite and recovery codes, atomic starting credits and separate market visibility. A PostgreSQL policy lock coordinates the pause with new trade transactions while preserving portfolio, cancellation and settlement paths.

Use a modular monolith with Java/Spring Boot and PostgreSQL, a React/TypeScript browser client and Docker development environments. Redis may support caches, rate limits and ephemeral delivery, never authoritative balances or matching order. Choose supported versions and hosting after repository inspection and deployment requirements are known.

## Modules and durable records
Identity/eligibility; market catalogue/rule versions; orders/matching; portfolio/positions; ledger; resolution/disputes; notifications; future payments; staff audit. Principal records: user, eligibility decision, market, rule version, order, command sequence, fill, position, journal/posting, reservation, resolution proposal, challenge, settlement batch, audit event and outbox message.

Client requests pass authenticated API and eligibility validation. Serialize commands per market using a durable sequence and a single active market writer with fencing; use database transactions and account/reservation locks to prevent overspending across markets. Assign authoritative order priority only when the accepted order and reserve commit atomically. The exact partition/locking implementation needs an ADR and concurrency proof before production.

Commit matching, order changes, collateral movements, positions and ledger effects atomically. Publish through a transactional outbox after commit; consumers deduplicate delivery. Return idempotent results by actor/operation/key with payload hash validation. WebSocket updates are advisory; reconnect via sequence/snapshot and recover authoritative state through the API.

## Money and state boundaries
Virtual credit and real-money ledgers/environments are separate. Store currency/unit explicitly and prohibit mixed-currency journals. Append-only double-entry ledger is the source of truth; cached balances must reconcile. External payment callbacks enter durable inboxes before posting. Future withdrawals reserve funds and require provider reconciliation; retries must not double pay.

## Recovery and operations
Define backup retention, recovery point/time targets and capacity targets before public pilot. Test restore and replay, ledger invariants, market-writer failover and outbox recovery. Observe matching latency, rejection rate, backlog, ledger imbalance, reserve coverage and reconciliation breaks. Keep an emergency stop for new orders, separate from controlled refunds and withdrawals. No infrastructure or third-party integration is selected by this design.

## Synthetic market liquidity

The local web profile exposes `GET /api/staff/market-liquidity` only to the MFA-authenticated pilot operator. It works independently of the pilot switch. The operator opens **Market liquidity · synthetic fixtures** or requests a refresh. Category filtering and sorting use the same response without polling. The client hides the data if refresh fails.

[MarketLiquidity](../src/main/java/com/projectforecast/web/MarketLiquidity.java) reads committed PostgreSQL state in a read-only repeatable-read transaction. The full reference query aggregates activity and a separate query aggregates current books using the same cutoff time. Both include only ordinary markets with publication state OPEN. Closed markets retain history. Open-order counts reflect stored status until cutoff processing releases the remainder. Books disappear at cutoff even if that processing is pending. The report returns market identifiers and aggregates only. The separate [rehearsal metrics](STAGE_4_PILOT_READINESS.md#internal-rehearsal-performance-dashboard) retain their cohort and time window.

[LiquidityDashboard](../src/main/java/com/projectforecast/web/LiquidityDashboard.java) serializes operator reads within each local web instance before acquiring a connection. Each refresh checks the published market list in a new read-only repeatable-read transaction. Reuse activity only when the market ID, command sequence, question, category and effective closure match. Recalculate changed markets in one batch, or all markets on cold start, zero reuse or more than 512 changes to bound SQL parameters. Always rebuild current books. Replace the in-memory aggregate map only after commit. Absent markets disappear with that replacement. On data access failure, discard the map and retry once via the original full query in a new transaction. A failed retry reaches the caller. The next request starts cold.

The trading engine advances the market sequence atomically with order and fill changes. No trading path waits on the refresh monitor. Restart all local web instances when restoring, reseeding or correcting data outside the engine, since those operations can reuse a sequence. Each restart rebuilds on demand. Only per-market activity and version metadata survive between requests. The cache itself performs no polling. The separate sampler below persists bounded history.

Each fill contributes two order observations and one matched quantity. Group by market and order sequence before counting. An order that first takes liquidity and then rests may later be a maker. Use the earliest taker sequence for that order and subtract its acceptance time from the execution command time. Immediate execution is zero seconds. Wait statistics exclude unexecuted orders. Fill and partial rates use executed quantities, so a cancelled remainder can count towards both a fill and a cancellation. Details are in the [acceptance plan](INTERNAL_PRODUCT.md#market-liquidity-analytics-13-december-2026).

### Historical liquidity

In local web mode [LiquiditySampler](../src/main/java/com/projectforecast/web/LiquiditySampler.java) runs on a dedicated single thread at startup and every five minutes. Set `forecast.liquidity-sampling=false` to disable new observations. It takes a committed dashboard snapshot before the separate write transaction, with a 500 ms lock wait limit on writes. A failed transaction rolls back every market and outcome. No orders are submitted and no missing history is inferred.

[Sampling recovery](LIQUIDITY_SAMPLING_RELIABILITY.md#recovery-contract) defaults to one attempt. In local web mode, `forecast.liquidity-retry=true` permits two fresh attempts after lock timeouts or serialization failures, within the original five-minute bucket and a two-second retry budget. Each attempt reads a fresh snapshot and writes one atomic batch. Failed captures skip the scan. Scan failures leave committed history in place.

Only the MFA pilot operator can read `GET /api/staff/market-liquidity/sampling`. [Sampling health](../src/main/java/com/projectforecast/web/LiquiditySamplingHealth.java) summarizes at most 288 completed cycles in memory. It reports the latest cycle and failure, last written observation, retries, confirmed row changes and delays. Counters reset on restart. Persisted market history remains the source for bucket coverage.

[LiquidityHistory](../src/main/java/com/projectforecast/web/LiquidityHistory.java) stores the first successful observation per market, outcome and UTC five-minute bucket. V14 reuses 288 slots per side. Conditional upserts reject same-bucket retries and older samples. The operator-only GET `/api/staff/market-liquidity/history?market=resolution-harbour&outcome=YES` rechecks scope and reads the current and previous 287 buckets, oldest first. This bounds storage and visibility. Stopped sampling can leave expired rows on disk until their slots are reused.

The chart shows one, six or 24 hours. YES and NO depth and spreads are independent. Market-wide totals are repeated on both sides and must never be summed across them. Changes are differences in lifetime counters between consecutive observed slots. A partial order counts when first executed. A cancelled remainder may also count as a cancellation. Missing baselines, gaps and declining counters have no delta. Missing sides have no spread. Closed markets have no executable depth. Repeated one-sided observations do not establish continuous conditions between samples.

### Provisional book health

The history endpoint checks current closure and [classifies the selected outcome](../src/main/java/com/projectforecast/web/LiquidityHealth.java) at request time in one read-only repeatable-read transaction. The last observed timestamp remains visible. The client refreshes on request. A closed market takes priority. No sample or a last observation older than five minutes means insufficient evidence. An empty book is reported immediately.

| Indicator | Observation rule |
| --- | --- |
| Healthy | Three consecutive buckets with at least five shares on each side and spread at most four credits |
| Limited | Latest two-sided observation falls between healthy and low thresholds |
| Low liquidity | Three consecutive buckets with spread at least ten credits or fewer than two shares on either side, with both sides quoted |
| One-sided | Three consecutive buckets with the same side missing and the other quoted |
| Insufficient evidence | A required run is incomplete, interrupted or stale |

Depth sums all prices. The five-share scenario tests size and the best spread independently. A one-minute withdrawal can occur between samples with no visible change to either depth observation. Never interpret the indicator as continuous availability or a promise of best-price execution. It informs the opt-in shortage rule. It drives no orders, trading permissions or public labels.

The [synthetic benchmark suite](LIQUIDITY_BENCHMARKS.md) exercises the transactional engine and repeatable-read dashboard in disposable schemas without starting the pilot.

### Price depth and execution

The [execution view](../web/src/ExecutionQuality.tsx) requests `GET /api/staff/market-liquidity/execution` with market, outcome, incoming side, limit and quantity on explicit submission. It hides results when input changes or a request fails. The existing operator role and published non-pilot filter apply. The [read model](../src/main/java/com/projectforecast/web/ExecutionQuality.java) uses a read-only repeatable-read transaction with a ten-second timeout. No order IDs, accounts, command keys or individual fills are returned.

For BUY, walk asks in ascending order up to the limit. For SELL, walk bids in descending order down to the limit. The estimate assumes an independent eligible participant with sufficient collateral. It cannot predict a particular account's self-trade or eligibility checks. Count all eligible shares, cap the immediate fill at the requested size and price only that fill. The last price used minus the initial best, in absolute credits, measures mechanical impact across levels. The next quote can be outside the limit or absent. It does not predict future prices. Disable estimates at cutoff.

Replay the selected market and outcome by command sequence, fetching 512 result rows at a time. Maintain only the opposing side aggregated into at most 99 prices. Add each opposing order's initial unfilled remainder, subtract subsequent executions at their maker prices and remove the actual released amount on cancellation. Compare an incoming order's pre-command walk to its recorded immediate quantity and credit total. Reconcile active depth to the final open book. Fail the request on mismatches. SQL work still scales with market history. Profile larger histories before enabling automatic refresh.

Lifetime statistics cover all accepted orders for that side and outcome, independently of the hypothetical limit and size. Immediate fills count each taker once. Later maker fills affect current completion status only. Divide summed integer credits by summed immediate shares for the weighted execution price. Sum adverse credit differences relative to each order's own initial best quote, then divide by total immediate shares. Display these ratios rounded to three decimal places. Zero executed shares have no average or slippage. The expected and actual averages should agree because the benchmark is the accepted book, not a previously displayed participant estimate.

Count an interruption when depth within the selected limit falls from sufficient to insufficient after an entire command. Its first subsequent recovery ends the interval. Ignore initial absence and exclude outstanding interruptions from duration counts. A short recovery takes strictly less than 300 seconds using accepted command timestamps. Closing does not manufacture a recovery. No alerts or health thresholds depend on this analysis.

### Operator alerts

The local sampler calls [LiquidityAlerts](../src/main/java/com/projectforecast/web/LiquidityAlerts.java) only after successful capture when both sampling and `forecast.liquidity-alerts.enabled` are enabled. Alerts default off. The scan uses a separate repeatable-read transaction, a ten-second timeout per attempt and the existing five-minute cadence. A concurrent market update can conflict with an episode insert. On a concurrency failure, roll back the scan timestamp and all episode changes together and retry in a new transaction up to twice. After exhaustion, leave previous episodes intact for the next scheduled scan. Only published non-pilot markets qualify. The MFA operator can inspect and review episodes at `/api/staff/liquidity-alerts`. No notifications, intervention or order-path writes.

- **Shortage.** Require three consecutive UTC buckets since first activity with low health or a consistently absent side. Empty samples count for both sides. A change from bids only to empty and back still lacks asks. The descriptive health rating retains its original categories.
- **Withdrawal.** Sum positive cancellation releases on the opposing side in the preceding five minutes, excluding the lower bound. Require at least five shares cancelled and either zero remaining depth or a fall of at least five shares and at least half. Reconstruct depth before the first cancellation from surviving earlier orders, their cancelled quantities and subsequent maker fills. Compare with all current resting shares, including replacements. This measures quantity across prices. A worse replacement price can mask local loss, and fills can contribute to a decline.
- **Slippage.** Sum adverse credits relative to each taker's best immediate fill across the same window, market, outcome and incoming side. Require both a total of at least shares × credits (default 15) and an average of at least three credits per share. Compare integer products without division.
- **Waiting.** Use the oldest entirely unfilled order at the current best price on its side. Require five minutes since placement and either no opposing quote or a spread of at most four credits. Time at the best price and intent are unknown.

The `forecast.liquidity-alerts` properties `shares`, `credits` and `minutes` default to 5, 3 and 5. The minutes setting applies only to waiting. V16 stores aggregate opening text with insert-only runtime access. Earlier rows have no explanation. Missing or stale latest observations skip evaluation. A gap within the shortage streak preserves an existing episode. A fresh clear scan rearms the rule, including when a rolling event expires. Closure ends the episode separately. Manual resolution requires acknowledgement and never rearms a rule by itself.

### Liquidity investigations

[Migration V17](../src/main/resources/db/migration/V17__liquidity_investigations.sql) exposes one case per published ordinary alert through a security-invoker view. A case exists at opening even when nobody acknowledges it. Historical cases remain accessible after recovery or market closure. The migration copies existing operator decisions into the journal, leaves absent classifications unknown and revokes runtime writes to the old review columns. The scanner retains its own clearance fields.

The local MFA operator uses three routes under `/api/staff/liquidity-investigations`.

| Request | Behaviour |
| --- | --- |
| GET collection | [Report](../src/main/java/com/projectforecast/web/InvestigationReports.java) across all matches and up to 20 cases ordered by descending alert ID. Use the returned exclusive `before` cursor for older cases. |
| GET /{id} | Opening evidence, complete review history and [nearby evidence](../src/main/java/com/projectforecast/web/InvestigationEvidence.java) in one repeatable-read snapshot. |
| POST /{id}/actions | [Review action](../src/main/java/com/projectforecast/web/LiquidityInvestigations.java) with CSRF protection, current revision and authenticated staff identity. Replaces the original alert acknowledgement and resolve routes. |

Acknowledgement starts review. A finding records a source, a classification and up to 500 characters of rationale. Completion accepts the latest finding. A correction appends another finding after completion without changing completion time. A duplicate must reference an earlier case on the same market. The service locks one alert, reads its latest revision and appends atomically. Repeating identical content by the same actor at the same revision succeeds once. A competing change returns HTTP 409. A database trigger prevents rewriting review history. No action changes trading, pauses a pilot, clears an alert or sends a notification.

The timeline shows up to 100 orders and cancellations closest to opening within 15 minutes either side, with immediate fill quantity, price range and total credits. It includes the intersecting five-minute sample buckets through the current time. Gaps may reflect expired samples, missing observations or an unfinished bucket. The opening text and operator journal persist. The surrounding samples are read on demand and can expire. No trader identifiers, command keys or raw execution rows are returned. The operator records which evidence informed a decision. The application does not track page views.

Reports filter by inclusive UTC opening dates, market ID or question substring, category, alert type, priority, review status and latest classification. Each page and its totals use one snapshot. Refreshing or paging takes a new snapshot. Medians use the lower middle observation in whole seconds, exclude missing timestamps and show a dash for empty groups. The missing-evidence count covers missing opening text only. Review duration measures elapsed time from acknowledgement through completion, including idle time. One case can be completed while its market condition persists.

### Blind replay

The [runner](../src/test/java/com/projectforecast/web/BlindRehearsalTest.java) uses a disposable PostgreSQL schema, test clock, real engine and explicit five-minute capture and scan calls. The scheduled worker stays disabled. The server restarts mid-replay. During the review period the clock returns to real UTC. No pilot starts. The [observation controller](../src/test/java/com/projectforecast/web/BlindSession.java) exists only on the test classpath with the blind-run profile. It uses the existing MFA investigation security rules for GET /blind and POST /blind/actions beneath the investigation path. The [React form](../web/src/BlindObservations.tsx) is opt-in through the rehearsal query parameter. That parameter grants no access.

Market selection is limited to the scenario list. The timeline reuses the ordinary bounded evidence query centred on the replay midpoint. Only an opaque market ID, outcome, time and observational evidence reach the operator. Up to 200 notes use per-request UUIDs. Repeated identical content is idempotent and conflicting reuse fails. The in-memory notes are separate from durable alert episodes. Freezing closes the controller and application before recording evaluation inputs. A failed or interrupted run requires a new session. See [moderator and scoring boundaries](BLIND_REHEARSAL.md#roles-and-isolation).
