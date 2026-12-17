# Synthetic liquidity benchmarks

## Scope and acceptance criteria

13 December 2026. Measure local, synchronous trading transactions against isolated PostgreSQL schemas. Use synthetic traders and fully backed virtual shares. Do not activate the pilot, contact external systems, change matching policy or time HTTP requests.

- Exercise balanced bursts, only bids, only asks, excess competing takers, a multi-level sweep, duplicate retries and cancellation of remaining orders. Include one-market and ten-market runs and a concurrent read of the existing analytics query.
- Standard verification must run a small deterministic workload mix. An opt-in extended run adds 1,000, 5,000, 10,000, 50,000 and 100,000 logical orders with bounded workers. No production capacity claim or timing gate.
- Require expected fill quantities, order counts, no overselling, complete backing, journal reconciliation, reserve release and identical replay in a second schema. Stop on unexpected rejection, timeout, inconsistent snapshot or mismatched results. Never report a failed scenario as a successful timing sample.
- Report aggregate throughput, mean, p50, p95 and p99 order service times, cancellation and snapshot timing, errors and order participation in fills. Exclude setup, minting, deliberate duplicates, validation and replay from order timing. No credentials, personal data, raw ledger dumps or uploaded artifacts.

## Running and reading the suite

Run `python3 local/test_db.py run` with the usual local prerequisites. Set `FORECAST_BENCHMARK=extended` before the command to include the longer comparisons. On GitHub, open the backend integration step in CI and search for `BENCH `. Extended runs include the six standard scenarios.

| Mode | Traders | Orders per scenario | Markets | Workload |
| --- | ---: | ---: | ---: | --- |
| Standard | 10 | 100 | 1 | 100 bids, 100 asks, 20 asks then 80 competing bids, or 99 asks then a 66-share sweep |
| Standard | 10 | 100 | 1 or 10 | Balanced, with concurrent analytics only on ten markets |
| Extended | 50 | 1,000 | 1 or 10 | Balanced, plus one-market full reads and paired ten-market full and incremental readers |
| Extended | 100 or 250 | 5,000 or 10,000 respectively | 10 | Balanced |
| Extended | 500 or 1,000 | 50,000 or 100,000 respectively | 25 or 50 respectively | Balanced |

Each synthetic user starts with 10,000 virtual credits. Sellers mint inventory through the engine. Balanced orders alternate one-share asks and bids at 50 across distinct sellers and buyers. Up to eight workers draw from each batch without think time. The business clock stays fixed. The concurrent reader starts with the workers and waits 100 ms between snapshots. The first read may see an empty book.

Throughput divides logical orders by summed batch wall time from worker release to last return. Latencies use a monotonic clock around synchronous calls, including connection and lock waits. Each millisecond field lists mean/p50/p95/p99 using nearest ranks for percentiles. The snapshot field repeats a single post-order measurement. Concurrent reads are separate. A missing sample is n/a. Filled orders count both sides, fills count each match once. Remaining orders are cancelled in a separate batch. Each batch retries its first command outside timing.

Only compare complete successful runs. Check for all six or fifteen lines and a passing job. Each successful scenario has zero errors by construction. Engine errors fail the test. Replay compares journal order within each market because independent markets can interleave posting IDs. The shared runner, JVM warm-up, fixed scenario order and database cache affect timings. Repeat matched comparisons before drawing conclusions about contention or analytics overhead.

## Snapshot investigation, 13 December 2026

Reproduce the 5,000 and 10,000 order outliers on the same isolated schemas used for replay. Separate the initial observation from repeated reads. Compare activity and book execution plans, estimates and buffer use before and after refreshing planner statistics on benchmark data only. Require equal complete snapshots under the fixed clock, unchanged reconciliation and replay, no live data or identifiers in output and no timing gate. Only adopt a query change supported by matched measurements.

The extended run compares the initial snapshot with two phases at 5,000 orders and above. Each phase warms up once, then collects seven repeated reads with the fixed business clock. The second phase follows an explicit ANALYZE of the four input tables as the test schema owner. PostgreSQL may also update statistics automatically during a run. The application role retains its existing privileges.

Read PROFILE fields as mean/p50/p95/p99 milliseconds. With seven samples both upper percentiles are the maximum, so compare medians and review the individual plans. Begin includes transaction setup and connection acquisition. Activity and books include JDBC mapping. Assembly combines the mapped results. Total also includes transaction completion. PLAN lines are separate diagnostic executions after sampling. Treat all diagnostics as provisional until the entire run passes.

For scale validation, run the extended checks with two additional balanced workloads of 50,000 orders across 25 markets and 100,000 across 50 markets. Require the same ledger checks, full replay, profile comparisons and zero unexpected errors. Keep these larger workloads out of normal PR verification.


In the [intermediate run](https://github.com/animitchel/project-forecast/actions/runs/49149436368), seven 10,000-order reads had a median of 1,242.501 ms before ANALYZE and 49.846 ms afterwards. The initial plan estimated 12 rows and returned 10,005 including five empty markets. Check the first-trade join for discarded rows when comparing the revised query. Require unchanged first-fill times for orders that rest, sweep or retain a cancelled remainder. These are diagnostic comparisons on shared runners.

## Incremental activity experiment, 13 December 2026

Compare per-market refresh with the full dashboard on the same synthetic data. Reuse only aggregate activity for unchanged published non-pilot markets. Check the committed sequence, displayed metadata and effective cutoff, read books anew, and discard absent rows. Require exact complete report equality after cold start, unchanged reads, a partial fill, retry, cancellation, cutoff and restart. Validate one-market misses against the original full result at scale. Measure full, unchanged and one-market refresh including transaction costs. Compare orders under concurrent full and incremental readers on matched workloads. Preserve the five-second statement timeout, reconciliation and replay. No application cache, trading writes, migrations, background jobs or historical storage in this experiment.

Read the four DELTA rows after the statistics refresh. Each of seven rounds times a full read, an unchanged read and a forced miss for one populated market in that order. Each includes the live order book and transaction boundaries. Compare the complete reports outside timing. The forced miss removes one cached entry without introducing a trade. Real changes are exercised separately by the lifecycle test and concurrent workload. The final two BENCH rows compare identical 1,000-order workloads on ten markets with a 100 ms pause between reads. The first read starts cold. Interpret differences as exploratory because the order is fixed, the sample is small and the runners are shared.

The original single-reader prototype retained a map per test schema and publishes replacement state only after transaction completion. It assumes immutable history and sequence advancement on every change to orders or fills. A restore, reseed or out-of-band correction requires a fresh reader. The [operator dashboard](SYSTEM_ARCHITECTURE.md#synthetic-market-liquidity) now supplies the incremental reader for these comparisons. The original full query remains the independent reference. Use the lifecycle and overlapping-refresh tests alongside repeated trading comparisons before extrapolating to other workloads.

## Sampling overhead, 13 December 2026

Run matched pairs of 400 balanced orders, 20 synthetic traders and ten active markets in disposable schemas. Alternate which treatment runs first. Use the real dashboard read and atomic sample writes every 100 ms after the previous capture while workers run. Advance a separate sampling clock by five minutes per capture so writes exercise distinct slots. Keep the engine clock fixed. Verify complete YES and NO coverage per observation, final order and fill totals, conservation and replay. Report elapsed capture time and order latencies separately. Exclude setup, validation and replay from timing. These accelerated measurements stress contention and do not estimate normal five-minute overhead or production capacity.

The [first paired run](https://github.com/animitchel/project-forecast/actions/runs/49170883071) on 13 December 2026 completed four pairs, 3,200 orders and 23 captures. Order throughput with sampling was higher in two pairs and lower in two. Per-run order p95 ranged from 32.4 to 62.2 ms without sampling and from 50.8 to 55.5 ms with sampling. The slowest capture took 175.7 ms. Check all eight SAMPLING lines and a successful job before using a run. The 100 ms pause follows completion of each capture. Compare equivalent workloads on the same runner. The short trials cannot isolate a stable overhead percentage.

The five-share fixture tests the difference between five available shares and a single available share at a 52-credit limit, with the best bid at 48. It also withdraws and restores the bid between two observations. This checks the limits of the sampling interval. It does not establish that the provisional thresholds predict future execution.

## Execution replay and alert preparation, 13 December 2026

- Build one deterministic history in an isolated synthetic market through the real trading engine. Standard CI checks 100 orders. Use `FORECAST_BENCHMARK=execution python3 local/test_db.py run` for cumulative checkpoints of 10,000, 50,000 and 100,000 orders in that same market. Preserve the existing extended suite as a separate mode.
- Each five-order cycle transfers five YES shares at 42, then returns them through two asks of two at 39 and three at 44. Advance the business clock one second per order. Both directions exchange 210 credits. Require zero residual depth, weighted prices of 42, buy slippage of three, sell slippage of zero and exact completion and gap counts.
- Measure first and repeated read-only repeatable-read execution reports on each side. Alternate sides across seven measured repetitions after the first pass. Include connection, SQL, reconciliation and transaction completion. Exclude HTTP, setup and assertions. Report median and maximum in milliseconds. Preserve timeouts, verify balances and replay the complete history in a second schema before publishing timings. No production capacity inference.
- Prepare test-only operator rules for persistent shortages, slippage, abrupt depth withdrawal and prolonged waits. Verify clear, repeated, interrupted, stale and closed cases, including differences between command-level interruptions and five-minute samples. No live alerts, automatic execution scans, polling changes or external delivery.

### Test-only alert candidates

Evaluate one fixed synthetic market, outcome and incoming side per rehearsal. Use a read-only transaction and the existing history scope. Require fresh evidence, reject duplicate or out-of-order evaluations and record only newly active conditions. A fresh clear observation rearms a condition. Stop on closure. Gaps must not count as evidence of recovery. Check these provisional examples using actual synthetic orders before proposing operator delivery.

| Candidate | Rehearsal condition |
| --- | --- |
| Shortage | Existing low or one-sided rating, or three consecutive empty samples |
| Slippage | At least five immediately executed shares in the last five minutes averaging at least three adverse credits per share against each taker's best fill |
| Withdrawal | One cancellation releases at least five opposing shares in the last five minutes |
| Waiting | At least one open order on the selected side remains entirely unfilled for five minutes |

Use an exclusive lower and inclusive upper bound for rolling windows. An unfilled order can be intentional. A large cancellation is neither proof of misconduct nor proof of an empty book. These rules have no notifications, user identifiers, live scheduler or effect on trading. Calibrate against operator-reviewed histories before choosing thresholds or delivery policy.

### First single-market measurements

[13 December 2026 CI run](https://github.com/animitchel/project-forecast/actions/runs/49179024168). Each EXECUTION field is first read / median of seven subsequent reads / maximum of the seven, in milliseconds. BUY runs before SELL in each round. A first read can already benefit from warm caches.

| Cumulative orders | BUY | SELL |
| ---: | ---: | ---: |
| 10,000 | 117.323 / 92.967 / 118.432 | 120.009 / 95.580 / 109.972 |
| 50,000 | 186.639 / 179.689 / 215.790 | 191.509 / 178.709 / 188.360 |
| 100,000 | 383.766 / 365.750 / 420.754 | 353.684 / 362.902 / 415.444 |

At the final checkpoint each side had 20,000 depth interruptions and 19,999 recoveries under five minutes, each lasting four simulated seconds. The book ended empty. These are deliberately repeated cycles with two participants and no concurrent writes during measurement. Keep full replay on demand. This experiment does not establish a safe scan frequency across many markets.

## Alert calibration, 14 December 2026

[Rule examples](../src/test/java/com/projectforecast/web/LiquidityCalibrationTest.java) compare the previous defaults with the [contextual rules](SYSTEM_ARCHITECTURE.md#operator-alerts). Keep the original 13 labels and supply depth and cancellation totals for the withdrawal examples. The split case previously supplied only the largest leg. The parked order has no opposing quote, so intent remains ambiguous.

| Original examples | Hits before → after | False alarms | Misses | Precision | Recall |
| --- | ---: | ---: | ---: | ---: | ---: |
| Slippage (5) | 1 → 2 | 0 → 0 | 2 → 1 | 100% → 100% | 33.3% → 66.7% |
| Withdrawal (4) | 1 → 2 | 1 → 0 | 1 → 0 | 50% → 100% | 50% → 100% |
| Waiting (4) | 2 → 2 | 1 → 1 | 0 → 0 | 66.7% → 66.7% | 100% → 100% |
| Total (13) | 4 → 6 | 2 → 1 | 3 → 1 | 66.7% → 85.7% | 57.1% → 85.7% |

Precision divides hits by all alerts. Recall divides hits by all labelled incidents. The missed sweep distributes 12 adverse credits over six shares. The parked order still raises a false alarm. Additional boundary examples cover three depth changes and two spreads. The new rules flag only the half-depth loss and the four-credit wait.

Score shortage separately on nine complete three-sample sequences. The previous rule catches three of five incidents and misses both mixed empty and one-sided sequences. The revised rule catches all five. Both stay quiet on the four controls (two pre-activity windows, a changing missing side and a healthy book). Precision remains 100% and recall moves from 60% to 100%. Gap and recovery checks exercise lifecycle behaviour separately.

[Database rehearsals](../src/test/java/com/projectforecast/web/PilotRehearsalTest.java) exercise actual commands and a controlled clock. Immediate scans detect both sweeps and a split withdrawal at zero simulated delay. The best untouched order triggers at 300 seconds and shortage at the third observation (600 seconds). A delayed scan detects an ask withdrawal after 299 seconds. Repeating a scan or restarting the application must add zero duplicate episodes. These timings reflect the test schedule. An event can escape detection when a scan fails or falls outside the rolling window.

These examples informed the rules. They cannot estimate live accuracy or establish a service target. Keep operator review and independent holdout cases outstanding.

### Concurrent scan check

The restart test first exposed a PostgreSQL serialization failure when the alert foreign key checked a market during a sequence update. After adding bounded whole-transaction retries, the local 14 December run recorded the following means on one synthetic market. Each round submits and cancels one bid. A barrier starts the competing scan alongside the writer.

| Phase | Pairs | Order and cancel | Scan |
| --- | ---: | ---: | ---: |
| Writer alone | 12 | 6.564 ms | — |
| Writer with concurrent scanner | 12 | 7.515 ms | 5.409 ms |

The observed difference was 0.951 ms per pair. The writer-only phase ran first, history grew between rounds and the sample is small. Repeat with alternating order and larger books before attributing a stable cost or changing cadence. Both sides retained a single episode through the concurrent phase. A stale scan preserved them until fresh evidence arrived.

## Investigation challenge, 14 December 2026

[Six scripted probes](../src/test/java/com/projectforecast/web/PilotRehearsalTest.java) use four ordinary markets, a controlled clock and actual virtual-credit orders. Labels are set before scanning and stay in test code. Score each market and rule at most once. Count absent alerts against the complete scenario list. Findings entered by operators have no effect on this score.

| Probe | Scripted expectation | Observed |
| --- | --- | --- |
| Eight-share sweep with 14 adverse credits | Material | Missed |
| Seven-share bid removed without replacement | Material | Detected |
| Bid replaced at 5 instead of 35 | Material loss at the old price | Missed |
| Bid replaced at 35 | Benign | Quiet |
| Intentionally parked replacement at 5 | Benign wait | False alarm |
| Competitive quote at 35 without a seller | Material wait | Detected |

Two hits, two misses, one false alarm and one quiet case give 66.7% precision and 50% recall. Three alerts appeared 90 simulated seconds after eligibility, with zero duplicates. This deliberately difficult set has different labels and denominators from the original 13 examples. The counts cannot establish a regression or real-world accuracy. A replacement can preserve total depth while removing liquidity at a given limit. The signed-off operator assessment remains outstanding.

The local concurrent restart exercise paired 12 order-and-cancel rounds with investigation detail reads followed by scans. Mean detail time was 4.563 ms and mean scan time was 6.155 ms. Command pairs averaged 8.087 ms alone and 9.920 ms during that phase. The two reads share a phase so this comparison cannot isolate the effect of either one. This is a small functional exercise with a growing book, without a latency gate.

### Blind operator rehearsal

1. A separate reviewer prepares new fictional books, defines eligible windows and labels material and benign conditions before running them. Include silent misses, short interruptions, mixed sides, substitutions at worse prices and delayed observations. Keep that answer key outside the operator session and out of the repository.
2. Run on an isolated migrated database with ordinary fixtures. Enable alert sampling for this local rehearsal only. Include known quiet intervals. Give the operator the market list and time range without expected outcomes.
3. Use the investigation report to find active and cleared cases. Record findings and evidence gaps. Record suspected silent incidents on the moderator worksheet below. Avoid live identities, credentials and trading interventions.
4. Freeze results before revealing labels. Join each alert to its market, outcome, side, rule and eligible interval. Count extra episodes separately. Include windows without alerts in recall. Report timing, duplicate count, disagreements and missing evidence before proposing changes.

| Scenario ID | Eligible interval UTC | First alert or none | Extra episodes | Acknowledgement delay | Review duration | Finding or silent observation | Evidence gap | Sealed label after review |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| | | | | | | | | |

### Automated rehearsal infrastructure, 15 December 2026

The [40-book replay](BLIND_REHEARSAL.md#automated-baseline) exercises the scanner, including deliberate gaps and overlaps, with 44 labelled windows. Use the [moderator guide](BLIND_REHEARSAL.md) for separately prepared books. The earlier six-probe challenge and this larger baseline have different denominators and cannot establish a change in accuracy. Retain the worksheet for independent qualitative observations.

### Expanded automated validation, 16 December 2026

The [ten-session stress test](LIQUIDITY_STRESS.md) covered 600 markets and 640 labelled windows. It found 405 of 539 scripted material incidents with 19 false alarms and no duplicate or unmatched episodes. Review the paired controls and limitations before interpreting the pooled rates. Independent human validation remains pending.

### Offline shadow evaluation, 16 December 2026

The [paired comparison](LIQUIDITY_SHADOW_EVALUATION.md) replays the original 600 markets and 600 fresh holdout markets. On the holdout the existing scanner recorded 79.4% precision and 66.2% recall. Combining price-sensitive depth, stale-sample reconstruction and cumulative cost reached 85.1% precision and 97.9% recall. Filtering ambiguous waits changed those rates to 100% and 86.9%. No candidate was adopted.

### Sampling contention and recovery, 16 December 2026

The [paired sampling study](LIQUIDITY_SAMPLING_RELIABILITY.md) reproduced a market-row lock timeout and confirmed complete rollback. Fresh retries recovered five of five short lock trials. Order latency varied under concurrent load, so keep retries opt-in and the immediate lock probe test-only.
