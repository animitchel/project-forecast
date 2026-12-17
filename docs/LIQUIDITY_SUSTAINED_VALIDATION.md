# Sustained sampling validation

## Requirements and acceptance criteria

Run ten seeded synthetic sessions with identical submitted command streams across sampling off, one attempt and bounded retry. Rotate mode order. Exercise normal load, 250, 500, 600, 1,000 and 2,500 ms holds, bursts, concentrated and distributed trading and recovery after disruption. Measure throughput, mean, p50, p95, p99 and maximum order latency, capture attempts, first-pass success, retry count, misses, consecutive gaps and recovery after release. Investigate the slowest orders with actual PostgreSQL blocking evidence. Distinguish direct contention on traded markets from indirect sampler interference.

Use the disabled mode as the trading reference and compare retry with single attempts separately. Explore 99.5% ordinary coverage, 95% recovery of short lock failures, at most 5% p95 and 10% p99 overhead and at most 5% throughput loss. Report inconclusive evidence and misses. These are research objectives only. Require no unexplained trading failures, partial or duplicate samples, balance or collateral mismatches or replay differences. Keep settlement replay in the full suite. Preserve production code, thresholds, trading locks, alert defaults and five-minute sampling. Human validation remains pending.
