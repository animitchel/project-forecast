# Liquidity sampling reliability

## Requirements and acceptance criteria

Reproduce the PostgreSQL market-row lock timeout in a disposable schema. Compare one ordinary attempt, bounded fresh retries and a fail-fast key-share lock probe under contention and concurrent matching. Keep the 500 ms lock timeout, five-minute cadence, first observation per slot, transaction atomicity, trading locks, detector thresholds and default-off alert collection. Adopt recovery only with measured benefit and acceptable trading cost. Preserve the existing benchmark assertions.

Report aggregate, process-local health to the MFA pilot operator only. Cover startup, disabled sampling, delay, degraded attempts, missed captures and recovery. Include scheduled and actual times, duration, expected and written rows, retry count, failure category, last success and consecutive failures. Keep credentials, query text, market identifiers and raw errors out. Preserve durable history across restart and label the lifetime of volatile diagnostics.

Require complete rollback, no invented or duplicated observations, no scan on capture failure and unchanged ledger, collateral, matching, settlement and liquidity digests. Test short and sustained contention, cancellation, cutoff, interruption, unavailable database, duplicate capture, restart and the interval boundary. Report paired order latency and capture coverage. Explore 99.5% ordinary success, 95% short contention recovery and at most 5% p95 order overhead. Small synthetic samples cannot establish operational guarantees. Independent human validation remains pending.

## Decision and scope, 16 December 2026

Keep one scheduled attempt by default. The optional retry recovered all five controlled short outages, but three of four trading pairs under contention exceeded the provisional 5% p95 overhead limit. Use retries only for local evaluation. Immediate key-share probes frequently exhausted the retry budget before the lock cleared. They remain test-only. No changes to trading, thresholds, alert enablement or the human review requirement.

The [original hosted failure](https://github.com/animitchel/project-forecast/actions/runs/49702020282/job/153101436634) reported PostgreSQL state `55P03` while inserting a sample and locking a market tuple. The [reproduction](../src/test/java/com/projectforecast/LiquiditySamplingBenchmarkTest.java) holds a market with the same `FOR UPDATE` lock used at order admission. Inserting the referencing sample must check the [market foreign key](../src/main/resources/db/migration/V14__liquidity_history.sql). With the lock held, the unchanged writer timed out, no rows from that batch survived and the next independent capture succeeded after release. This demonstrates a sufficient mechanism. The original blocking transaction was not recorded.

## Local measurements

The measured evaluation used disposable PostgreSQL schemas with 10 synthetic trading markets, 20 funded traders and 400 orders per run across eight workers. Each completed workload had 200 fills. The benchmark checked committed rows per timestamp, accounting invariants and deterministic replay. It advanced a private sampling clock by five minutes between attempts with roughly 100 ms of real time between captures. This deliberately amplifies contention. It does not measure ordinary five-minute traffic.

### Fixed 600 ms market lock

Five trials per method, holding the last benchmark market from just before dispatch. Each successful transaction wrote 30 rows including other eligible fixtures. Elapsed times cover the whole capture cycle including reads, waiting and backoff.

| Method | Complete | Cycle duration range | Observation |
| --- | ---: | ---: | --- |
| Single attempt | 0/5 | 516–527 ms | Lock timeout on every trial |
| Fresh retry | 5/5 | 609–615 ms | One retry per trial |
| Immediate probe | 0/5 | 174–181 ms | Both retries exhausted |

This experiment measures a short hold near the lock limit. Scheduling and query time affect how much of that hold overlaps a write. The separate reproduction holds the lock until the writer fails. A sustained lock test also checks the exhausted recovery path.

### Ordinary concurrent workload

Four rotating runs per condition, 6,400 orders in total. Times below are medians of four per-run nearest-rank percentiles. Counts vary because capture continues until the workers finish.

| Sampling mode | Successful cycles | Retries | Order p95 ms | Order p99 ms |
| --- | ---: | ---: | ---: | ---: |
| Off | — | — | 27.69 | 88.43 |
| Single attempt | 18/18 | 0 | 25.77 | 71.44 |
| Fresh retry | 20/20 | 0 | 28.76 | 69.62 |
| Immediate probe | 0/8 | 16 | 24.59 | 68.13 |

The retry path did not activate in this workload. The p95 difference between the single and retry modes therefore cannot be attributed to retrying. An earlier exploratory run also saw no retries under ordinary load, and the immediate probe completed only 6 of 14 cycles. Small counts cannot substantiate 99.5% reliability.

### Concurrent trading during an injected lock

Four alternating pairs, another 3,200 orders. An additional eligible market outside the order workload was locked for 600 ms at the start of each run. This isolates the indirect impact of a sampling transaction waiting while holding locks on other markets. The blocker can release before the writer reaches its own limit.

| Pair | Single p95 ms | Retry p95 ms | Single captures | Retry captures | Retries |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 39.996 | 43.938 | 5/5 | 5/5 | 1 |
| 2 | 30.700 | 33.930 | 4/5 | 5/5 | 0 |
| 3 | 34.910 | 29.357 | 4/4 | 4/4 | 1 |
| 4 | 23.838 | 26.522 | 4/5 | 4/4 | 1 |

The retry mode completed 18/18 cycles versus 17/19 for one attempt. Median run p95 was 31.64 ms versus 32.81 ms. Median run p99 was 543.27 ms versus 531.13 ms. The upper tail merits further investigation even with a lower median p95. Paired variations and small samples preclude a general latency guarantee.

A repeat during full verification completed 18/18 cycles with retries and 18/21 with one attempt in the injected trading workload. Two of four retry pairs exceeded the 5% p95 overhead objective on that repeat. This variability reinforces the decision to keep retries opt-in.

## Sustained follow-up, 17 December 2026

The [ten-session comparison](LIQUIDITY_SUSTAINED_VALIDATION.md) found that repeated fixture locks delayed orders even with a single attempt. Both modes missed exploratory trading objectives under accelerated sampling. Retain the current recovery contract and measure lock ownership and connection waits separately before proposing changes.

## Recovery contract

The [capture coordinator](../src/main/java/com/projectforecast/web/SamplingCapture.java) allows at most two retries for lock timeout (55P03) and serialization failure (40001). Backoff is 50 then 100 ms. A fresh snapshot and a new write transaction follow each rollback. Retry admission, the end of the read and the point immediately before returning from the write transaction check the two-second monotonic budget, the original UTC bucket and the next scheduled interval. The guard can roll back an expired retry. It cannot interrupt an in-flight driver call or guarantee the wall-clock completion time of a database commit.

Other SQL failures, query cancellation, unavailable connections and interruption receive no scheduled retry. The dashboard's existing fallback from incremental to full reads is unchanged. A failed capture suppresses the alert scan. A failed alert scan leaves the committed capture and prior alert episodes intact. An expired scheduled invocation is skipped. The next invocation uses the current snapshot. Never infer recovery, create a historical sample or backdate a current one.

## Operator diagnostics

After MFA sign-in, open **Market liquidity** and **Sampling health**. Use **Refresh snapshot** to refresh the report. The [read-only endpoint](../src/main/java/com/projectforecast/web/LiquiditySamplingHealth.java) is restricted to the pilot operator. It returns aggregate times, row counts, retries and sanitized categories. No raw errors or account, market or order identifiers are included.

- **Disabled** and **Starting** distinguish inactive sampling from waiting for the first completed cycle.
- **Healthy** means the last cycle completed normally. **Delayed** indicates a start more than five seconds late or no new completed cycle five seconds after the next due time. This is a display convention.
- **Degraded** means a retry succeeded. **Gap** means a cycle failed. Check individual market history to determine which buckets lack evidence.
- **Recovering** marks the first normal success after a failed cycle. It does not clear a historical gap.

Cycle totals cover up to 288 completed cycles in the current process. The last failure, last written observation and consecutive failures are tracked since startup. A same-bucket duplicate can commit with zero rows written and leaves the previous successful observation timestamp intact. Written counts represent confirmed database changes. A connection failure during commit can leave the actual outcome unknown. Restart clears diagnostics while persisted observations remain available. Sampling health and the separate alert scan watermark answer different questions.

## Reproduction

Use the [local verification setup](CI.md#local-reproduction) with a dedicated Compose project. Ordinary verification reproduces the timeout, runs a short strategy comparison and tests rollback and recovery. To include the two longer paired trading tests and five lock trials per method, run the following command.

```sh
FORECAST_BENCHMARK=sampling MAVEN_ARGS=-Dtest=LiquiditySamplingBenchmarkTest python3 local/test_db.py run
```

Inspect `LOCK`, `PAIRED` and `CONTENDED` lines. Order timing columns are mean, p50, p95 and p99 in milliseconds. Compare repeated runs before changing defaults. The immediate probe takes ordered `FOR KEY SHARE NOWAIT` locks in the same write transaction before the normal inserts. It retains the foreign keys and fails fast if an eligible row is busy.

For a local operator exercise after migration, use `JAVA_TOOL_OPTIONS=-Dforecast.liquidity-retry=true ./local/with-db.sh web`. Omit that property to restore the single-attempt default. The setting does not enable alerts. Database unavailability and interruption are simulated at the capture boundary. Real PostgreSQL tests cover contention, rollback, retry expiry, cancellation, closure and failed alert scans.
