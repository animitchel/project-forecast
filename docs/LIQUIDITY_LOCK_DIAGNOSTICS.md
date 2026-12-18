# Liquidity writer and order diagnostics

## Requirements and acceptance criteria

Follow [D072](DECISIONS.md) using the [sustained plan](LIQUIDITY_SUSTAINED_VALIDATION.md). Run a warm-up and five rotated repetitions per seed with sampling off, the original writer, a prepared batch and a single multi-row upsert. Compare one attempt first. Only follow up with retries for a candidate showing repeatable improvement under contention without sacrificing coverage. Keep long runs opt-in.

Measure order pool checkout, preparation, market lock query, subsequent processing, completion and total time. Measure snapshot, write checkout, statement, commit, rollback and write span. Retain blocking evidence and distinguish estimates from observed waits. Report paired throughput, p95 and p99 against OFF and the original. Retain exploratory limits of 5% throughput loss, 5% p95 and 10% p99 overhead, 99.5% ordinary coverage and 95% short-failure recovery. Report uncertainty and misses.

Require unchanged observation contents, first observation per five-minute bucket, slot reuse, atomic rollback, foreign keys, 500 ms timeout, duplicate suppression, accounting invariants and replay. Require successful full verification including settlement and restore. Keep application code, locks, defaults, detection and release gates unchanged. Independent human validation remains pending.

## Reproduce locally

Select the [project runtimes](../README.md#select-the-project-runtimes), start Docker and leave the machine free of other benchmarks. Use a private log outside the checkout. Inspect the exit status and [cleanup](LOCAL_DATABASE_SECURITY.md#disposable-database-tests) before extracting results.

```sh
umask 077
log=$(mktemp)
FORECAST_BENCHMARK=writers MAVEN_ARGS=-Dtest=SamplingWriterComparisonTest python3 local/test_db.py run >"$log" 2>&1 &&
  python3 local/writer_results.py <"$log" >writer-results.csv
```

The [comparison](../src/test/java/com/projectforecast/SamplingWriterComparisonTest.java) warms each mode on 6200 once, then rotates the starting mode by seed and repetition. Each run uses a new disposable schema and replays the accepted commands in another. The four modes share submitted commands, the instrumented pool and the [original injector](../src/test/java/com/projectforecast/SustainedSamplingTest.java). OFF still receives the injected holds. The observer waits 100 ms between captures and advances a private clock by five minutes. Counts of opportunities differ. Neither timing nor lock scheduling is deterministic.

ORIGINAL calls the existing writer. The [two alternatives](../src/test/java/com/projectforecast/web/ComparisonWriter.java) assemble the same ordered parameters before starting one transaction. BATCH executes a prepared JDBC batch. MULTI submits a single multi-row upsert. Neither splits a snapshot, skips busy markets or changes the market foreign key. The [regression test](../src/test/java/com/projectforecast/SamplingLockDiagnosticsTest.java) exercises the guard after all writes, compares committed rows across implementations, changes the book within the same slot and verifies replacement a day later.

## Reading the measurements

[The test-only data source](../src/test/java/com/projectforecast/SamplingTimings.java) wraps JDBC calls on the measured threads. Setup, the injector, duplicate order check and replay are outside the spans. Monotonic durations include instrumentation overhead. Compare within this experiment. Percentiles from separate distributions cannot be added or subtracted to reconstruct individual orders.

- Each SUSTAINED line retains the [original metrics](LIQUIDITY_SUSTAINED_VALIDATION.md#reproduction). COMPARE identifies the repetition, seed and writer. STAGE adds a stage name, count, mean/p50/p95/p99 and maximum in milliseconds. The [extractor](../local/writer_results.py) checks the rotation and retains means and p99s alongside end-to-end results. Blank means unobserved. Recovery of −1 means no observed commit after release.
- Pool metrics time checkout, including any connection creation or validation. Prepare runs from checkout return to market query execution. Market times the trading engine's market FOR UPDATE execution including database work and transport. Processing spans its return through result mapping, eligibility, matching, ledger, audit and preparation for commit. Order commit times the JDBC call. Total order time also includes transaction setup and cleanup.
- Snapshot includes the read transaction. Write includes parameter assembly, pool checkout and the entire transaction. FirstWrite ends at the first successful insert execution return. Statement measures one row for ORIGINAL, one batch or one multi-row call otherwise. FailedStatement records thrown executions. Write commit and rollback measure JDBC calls separately.
- AfterFirst and AfterLast run from the respective successful execution return until the writer exits, including any subsequent rollback. For ORIGINAL the first interval estimates time retaining earlier locks. For BATCH and MULTI both begin only after the entire operation returns. They omit lock time inside that operation and cannot establish faster lock release. Use full write time, downstream blocking and paired order measurements together.
- Direct and downstream peaks come from PostgreSQL blocking edges sampled during the injected hold. Polling misses short waits. These counts corroborate chains at scenario level. They cannot identify the blocker of each individual order or measure pure lock wait time.

## Retry follow-up design

Run both candidates on the repeated 600 ms fixture holds (6206). Both improved median p95 versus ORIGINAL and committed a greater fraction of burst cycles. Rotate BATCH and MULTI with ONCE and RETRY for five repetitions after a warm-up. Compare completed observations, first-pass failures, recovered cycles, extra attempts, longest gap, throughput and p99 within writer. Use the original retry limits and the same replay assertions. Treat this as a selected stress case. It cannot establish general recovery reliability.

```sh
umask 077
log=$(mktemp)
FORECAST_BENCHMARK=writer-retries MAVEN_ARGS=-Dtest=SamplingWriterComparisonTest python3 local/test_db.py run >"$log" 2>&1 &&
  python3 local/writer_results.py --bursts <"$log" >writer-retries.csv
```

## Results on 17 December 2026

The [primary measurements](liquidity-lock-results.csv) cover 200 runs, 600,000 synthetic orders and 300,000 expected fills before replay. Four warm-ups are excluded. An earlier interrupted run encountered duplicate generated migration files and contributed no measurements. The complete experiment used a clean local source copy. All included runs passed coverage consistency, fill, accounting and replay checks.

### Paired comparisons

For each seed and repetition, compute 100 × (writer / reference − 1). Each cell reports the median change across 50 pairs and the number outside the exploratory limit. Negative throughput indicates a slowdown. Comparisons against ORIGINAL describe incremental cost. Only OFF measures total overhead.

| Writer vs reference | Orders/s (loss ≤5%) | p95 (increase ≤5%) | p99 (increase ≤10%) |
| --- | ---: | ---: | ---: |
| ORIGINAL vs OFF | −18.8%, 43/50 | +24.2%, 46/50 | +39.8%, 40/50 |
| BATCH vs OFF | −18.2%, 37/50 | +15.6%, 46/50 | +22.5%, 33/50 |
| MULTI vs OFF | −17.3%, 36/50 | +12.6%, 41/50 | +24.6%, 34/50 |
| BATCH vs ORIGINAL | +2.1%, 0/50 | −6.6%, 2/50 | −4.1%, 2/50 |
| MULTI vs ORIGINAL | +1.8%, 1/50 | −10.5%, 0/50 | −2.9%, 4/50 |

BATCH improved p95 in 46 pairs and MULTI in 47. Normal-load median run-average write duration fell from 34.5 ms to 26.9 and 26.7 ms. Overall commits were 960/1,038, 989/1,060 and 986/1,064 respectively. Normal load produced 89/89, 97/97 and 95/95. Each sample is too small to establish 99.5% reliability. Unequal cycle counts, common workloads within runs, repeated seeds and a single machine limit inference.

### Where orders waited

Medians of five run-level measurements, in milliseconds except orders/s and peak downstream sessions. Checkout times below 0.01 ms are shown as <0.01. The last two rows show direct trading contention with sampling disabled.

| Seed and writer | Orders/s | Order p99 | Pool p99 | Market query p99 | Peak downstream |
| --- | ---: | ---: | ---: | ---: | ---: |
| 6206 OFF | 777 | 28.7 | <0.01 | 18.5 | 0 |
| 6206 ORIGINAL | 368 | 539.4 | <0.01 | 521.1 | 6 |
| 6206 BATCH | 379 | 526.7 | <0.01 | 512.0 | 7 |
| 6206 MULTI | 378 | 525.6 | <0.01 | 508.0 | 6 |
| 6207 OFF | 244 | 694.9 | 610.6 | 561.8 | 8 |
| 6208 OFF | 786 | 656.1 | 641.1 | 11.3 | 4 |

On 6206 the injector locks a fixture outside the order stream. The market-query tail and observed downstream sessions persist with both alternatives. Both still check foreign keys inside one transaction. Reducing round trips leaves the transaction vulnerable to waiting on a later market. On 6209 the median order p99 stayed above 524 ms for all writers versus 22.9 ms with sampling off.

On the concentrated 16-worker workload (6207), both checkout and market queries have long tails even with sampling disabled. On the distributed 32-worker workload (6208), checkout dominates at p99 with sampling disabled. Direct lock waits can themselves tie up connections. These measurements cannot establish that increasing pool size would improve throughput.

### Retry results

The [burst follow-up](liquidity-lock-retries.csv) adds 20 measured runs and 40,000 orders before replay. Exclude four warm-ups. Counts are totals, gap is the longest consecutive miss streak and timing columns are medians across five runs.

| Writer | Attempt policy | First pass | Committed | Extra attempts | Gap | Orders/s | Order p99 ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| BATCH | ONCE | 79/99 | 79/99 | 0 | 1 | 383.6 | 529.9 |
| BATCH | RETRY | 75/90 | 90/90 | 15 | 0 | 383.8 | 519.6 |
| MULTI | ONCE | 82/102 | 82/102 | 0 | 1 | 383.1 | 528.2 |
| MULTI | RETRY | 70/89 | 89/89 | 19 | 0 | 379.0 | 525.9 |

Retries recovered 15/15 and 19/19 first-pass failures respectively. Fewer cycles started in both cases. Even pooling the 34 recoveries under an independent-trial assumption gives a two-sided 95% Wilson lower bound of about 90%. These repeated holds share timing and workload. The 95% recovery objective remains unproven. Neither variant removed the half-second order tail.

## Decision

Keep both alternatives test-only. Preserve the original writer, single-attempt default, local retry opt-in, 500 ms timeout, sampling interval and all trading and release controls. A future experiment could vary the blocked fixture's position in the ordered market list while keeping the workload and pool fixed. Separately vary worker concurrency with sampling off. This would test how much the blocking chain depends on earlier markets and how checkout latency changes with demand. Independent human validation remains pending.
