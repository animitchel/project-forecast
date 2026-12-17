# Sustained sampling validation

## Requirements and acceptance criteria

Run ten seeded synthetic sessions with identical submitted command streams across sampling off, one attempt and bounded retry. Rotate mode order. Exercise normal load, 250, 500, 600, 1,000 and 2,500 ms holds, bursts, concentrated and distributed trading and recovery after disruption. Measure throughput, mean, p50, p95, p99 and maximum order latency, capture attempts, first-pass success, retry count, misses, consecutive gaps and recovery after release. Investigate the slowest orders with actual PostgreSQL blocking evidence. Distinguish direct contention on traded markets from indirect sampler interference.

Use the disabled mode as the trading reference and compare retry with single attempts separately. Explore 99.5% ordinary coverage, 95% recovery of short lock failures, at most 5% p95 and 10% p99 overhead and at most 5% throughput loss. Report inconclusive evidence and misses. These are research objectives only. Require no unexplained trading failures, partial or duplicate samples, balance or collateral mismatches or replay differences. Keep settlement replay in the full suite. Preserve production code, thresholds, trading locks, alert defaults and five-minute sampling. Human validation remains pending.

## Reproduction

Select the [project runtimes](../README.md#select-the-project-runtimes) and start Docker. Run from a clean checkout with no other benchmarks active.

```sh
FORECAST_BENCHMARK=sustained MAVEN_ARGS=-Dtest=SustainedSamplingTest python3 local/test_db.py run
```

The [test](../src/test/java/com/projectforecast/SustainedSamplingTest.java) uses fresh PostgreSQL schemas for each run and replay. [Disposable database cleanup](LOCAL_DATABASE_SECURITY.md#disposable-database-tests) removes successful projects. Ordinary CI checks plan determinism without running the long experiment. Log only aggregate results for review. Each completed `SUSTAINED` line gives seed, scenario, mode, orders per second, mean/p50/p95/p99 order milliseconds, maximum milliseconds, cycles, first-pass commits, total commits, retries, longest failure streak, milliseconds from final release to the first subsequent commit completion (-1 if unobserved), peak direct waiters and peak second-hop waiters.

| Seed | Scenario | Hold × repetitions | Locked markets | Markets | Traders | Orders per mode | Workers |
| --- | --- | --- | --- | ---: | ---: | ---: | ---: |
| 6200 | Normal | None | None | 10 | 40 | 2,000 | 8 |
| 6201 | Short | 250 ms × 1 | Fixture | 10 | 40 | 2,000 | 8 |
| 6202 | Boundary | 500 ms × 1 | Fixture | 10 | 40 | 2,000 | 8 |
| 6203 | Recoverable | 600 ms × 1 | Fixture | 10 | 40 | 2,000 | 8 |
| 6204 | Extended | 1,000 ms × 1 | Fixture | 10 | 40 | 2,000 | 8 |
| 6205 | Exhausted | 2,500 ms × 1 | Fixture | 10 | 40 | 2,000 | 8 |
| 6206 | Bursts | 600 ms × 5 | Fixture | 10 | 40 | 2,000 | 8 |
| 6207 | Hot | 600 ms × 3 | One traded | 10 | 40 | 2,000 | 16 |
| 6208 | Distributed | 600 ms × 5 | Ten traded | 100 | 200 | 10,000 | 32 |
| 6209 | Recovery | 2,500 ms × 2 | Fixture | 20 | 80 | 4,000 | 8 |

Each session shuffles matched single-share orders with a seeded Java Random. The hot session sends 82% of orders to one market. The submitted list is fixed across modes. Actual execution order, transaction timing and sample counts depend on scheduling. Rotate OFF, ONCE and RETRY by one position each session. OFF still experiences the injected locks. The first hold begins just before worker dispatch. Subsequent holds follow 200 ms gaps. The fixture is an eligible market outside the order stream. The distributed holder takes all ten locks in one transaction.

The observer waits about 100 ms between completed cycles and advances a private clock five minutes per cycle. This amplifies contention. Throughput counts completed orders over worker wall time, excluding preparation, replay and observer work after the final order. Timings include connection acquisition and transaction completion. Percentiles use nearest rank. During holds, the injector polls PostgreSQL lock waits about every 25 ms on its own connection. First-hop sessions are blocked by the injector. Second-hop sessions are blocked by those waiters. Peaks may occur at different times. Polling can miss brief waits and does not measure individual order wait duration.

## Investigating the latency tail

**Indirect blocking.** No order trades the injected fixture in 6201–6206 or 6209. The [dashboard](../src/main/java/com/projectforecast/web/LiquidityDashboard.java) enumerates eligible markets by ID. The [writer](../src/main/java/com/projectforecast/web/LiquidityHistory.java) inserts both outcomes in one transaction. The [foreign key](../src/main/resources/db/migration/V14__liquidity_history.sql) requires a check on each referenced market. By the time the writer reaches the locked fixture it can already hold key-share locks on traded rows. [Order admission](../src/main/java/com/projectforecast/TradingEngine.java) requests FOR UPDATE on those rows. The [earlier reproduction](LIQUIDITY_SAMPLING_RELIABILITY.md) established the timeout and rollback mechanism.

In 6202 a single direct waiter had up to six downstream waiters with ONCE and seven with RETRY. OFF showed neither. Worst orders took 525 and 541 ms respectively, versus 144 ms with OFF. Neither mode retried. In 6206 both sampling modes reached six downstream waiters. Their p99 rose from 31 ms with OFF to 538 and 527 ms. Throughput dropped from 777 to 377 and 378 orders/s. Repeated pauses affected enough orders to move p99 even though median latency stayed near 9 ms. These observations support the lock-chain explanation. Aggregate peaks cannot attribute every slow order to an individual lock.

**Recovery versus delay.** In 6203 and 6204 RETRY recovered one first-pass failure each. In 6206 it recovered three. In 6205 the 2,500 ms hold outlasted a retry cycle. ONCE missed three consecutive cycles and RETRY missed one. Both committed 16 cycles, with different denominators because retries occupy observer time. A higher fraction of completed cycles alone can obscure reduced capture opportunities. In 6204 RETRY p99 was 98 ms versus 46 ms with ONCE. Both had a slowest order above 550 ms. With one observation per mode per scenario, scheduling and retry effects cannot be separated reliably.

**Direct blocking.** With 82% of orders on the hot market, OFF already reached 742 ms p99 and eight second-hop waiters. ONCE recorded the study's slowest individual order at 2,872 ms despite no retries. In 6208 OFF recorded seven direct waiters and a 2,135 ms maximum. RETRY reached eight direct waiters, a 2,819 ms maximum and one failed cycle despite retrying. This differs from the fixture cases where OFF had zero lock-chain observations. Queueing behind other orders and competition for pooled connections are plausible contributors at 16–32 workers. Connection acquisition and individual transaction waits were not timed separately. The evidence cannot assign those multi-second extremes to the sampler.

**After disruption.** Following the last 2,500 ms hold in 6209 the next successful cycle finished 7 ms after release with ONCE and 117 ms with RETRY. Both committed 27 cycles. Longest failure streaks were three and one. Across injected sessions, the largest observed post-release completion delays were 779 ms with ONCE (hot) and 354 ms with RETRY (distributed). These figures include in-flight cycles and accelerated scheduling. They cannot predict the delay until the next real five-minute observation.

## Results, 17 December 2026

Local PostgreSQL 18.7, Java 25.0.5.1. All 30 measured runs completed with 90,000 submitted orders and 45,000 fills before replay. The test verified complete per-timestamp row counts, unique slots within the run, expected fills, idempotent resubmission, balances, reserves, collateral and replay of accepted commands and journals. No unexpected trading errors or deadlocks surfaced. All observed first-pass failures in the sampling modes were lock timeouts.

Triples show OFF / ONCE / RETRY. Timings are milliseconds. Capture columns show committed cycles over started cycles. See the [aggregate measurements](liquidity-sustained-results.csv) for the full breakdown.

| Seed | Orders/s | p95 | p99 | ONCE | RETRY | Extra attempts |
| --- | --- | --- | --- | ---: | ---: | ---: |
| 6200 | 650.1 / 630.2 / 658.4 | 24.3 / 29.5 / 28.0 | 33.5 / 45.9 / 44.0 | 21/21 | 19/19 | 0 |
| 6201 | 717.3 / 635.6 / 532.3 | 22.1 / 28.9 / 36.2 | 33.6 / 51.2 / 64.9 | 20/20 | 22/22 | 0 |
| 6202 | 712.3 / 589.4 / 580.9 | 22.8 / 27.0 / 27.0 | 35.4 / 41.1 / 39.8 | 21/21 | 21/21 | 0 |
| 6203 | 725.3 / 535.7 / 580.6 | 21.8 / 29.1 / 25.8 | 36.0 / 55.4 / 38.6 | 21/22 | 21/21 | 1 |
| 6204 | 771.8 / 540.3 / 558.8 | 20.5 / 28.1 / 28.2 | 29.8 / 45.6 / 98.1 | 19/20 | 18/18 | 1 |
| 6205 | 765.4 / 419.1 / 417.5 | 20.3 / 27.3 / 26.8 | 30.0 / 523.2 / 530.5 | 16/19 | 16/17 | 3 |
| 6206 | 777.0 / 377.2 / 378.4 | 20.1 / 27.7 / 26.4 | 30.9 / 538.0 / 526.6 | 15/19 | 17/17 | 3 |
| 6207 | 245.7 / 236.8 / 238.8 | 239.0 / 269.2 / 263.1 | 742.0 / 714.9 / 709.8 | 10/10 | 11/11 | 0 |
| 6208 | 714.8 / 747.3 / 708.5 | 217.3 / 215.5 / 229.0 | 673.0 / 694.4 / 729.6 | 19/20 | 18/19 | 1 |
| 6209 | 825.1 / 437.9 / 417.6 | 17.7 / 23.5 / 26.4 | 24.4 / 525.9 / 523.7 | 27/33 | 27/29 | 5 |

### Coverage and uncertainty

- ONCE committed 189/205 (92.2%). RETRY committed 183/194 on the first pass, recovered seven of eleven initial failures with 14 extra attempts and committed 190/194 overall (97.9%). The combined counts mix workloads with different cycle opportunities.
- Normal load completed 40/40 across the two sampling modes. The 95% Wilson interval is 91.2–100% under an independent-cycle assumption. Even that assumption cannot establish 99.5% coverage.
- For short, indirect holds up to 600 ms (6201–6203 and 6206), RETRY recovered 4/4 first-pass failures (95% Wilson interval 51.0–100%). The direct 600 ms sessions added one unrecovered failure, giving 4/5 across both kinds of short hold. The 95% recovery objective remains unproven. Cycles share a database and schedule within a run. The intervals illustrate sample-size limitations and do not guarantee operational reliability.

### Trading objectives

Each cell gives the median of ten within-session percentage changes and the number of sessions outside the objective. Negative throughput means fewer orders/s. Use the individual comparisons above to interpret heterogeneous sessions.

| Comparison | Throughput (loss ≤5%) | p95 (increase ≤5%) | p99 (increase ≤10%) |
| --- | ---: | ---: | ---: |
| ONCE versus OFF | −21.7%, 7/10 | +31.7%, 9/10 | +52.6%, 8/10 |
| RETRY versus OFF | −22.9%, 7/10 | +24.9%, 10/10 | +62.2%, 7/10 |
| RETRY versus ONCE | −0.03%, 2/10 | −0.9%, 3/10 | −0.6%, 2/10 |

## Decision

Keep one attempt by default and bounded retry opt-in. The accelerated study missed trading objectives in both sampling modes. Relative to ONCE, RETRY showed mixed results and no consistent latency advantage. Small samples, a cold first baseline, different seeds per scenario and one run per mode limit inference. The next engineering experiment should measure connection acquisition separately from market-lock waits and test whether the writer can shorten the time it holds locks across markets. Require the same atomicity, foreign keys and replay guarantees. Keep the [blind operator rehearsal](BLIND_REHEARSAL.md) pending independent participants. No change to detection, escalation or release eligibility.
