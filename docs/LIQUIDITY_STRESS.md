# Automated liquidity stress test

## Requirements and acceptance criteria

Run ten fixed seeds through the exchange and existing alert scanner in separate disposable PostgreSQL schemas. Use 60 distinct markets per session, 600 in total. Cover both outcomes, overlapping conditions, partial fills, replacement prices, variable execution costs, waits, missing observations, recovery and closure. Keep the original 40-book rehearsal separate.

Seal scripted labels before replay. Report per-session and pooled window counts, precision, recall, detection delay, duplicates and unmatched episodes. Reconcile every miss and false alarm to a pattern and inspect paired controls. Check that the second 900 restart and repeated scan preserve episodes and that balances, journals, reserves and collateral reconcile before and after freeze. Require deterministic results on rerun. Report elapsed time separately from simulated delay.

This is sequential synthetic stress testing. Independent human investigation remains pending. Preserve the five-minute cadence, existing thresholds, default-disabled collection and escalation policy.

## Results on 16 December 2026

The scanner found 405 of 539 material windows. Of the 424 windows that generated alerts, 405 were material. The scripted exercise deliberately overrepresents incidents. The rates describe this mix of cases only.

| Seed | Hits | Misses | False alarms | Quiet | Precision | Recall | Replay ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 5900 | 39 | 16 | 1 | 8 | 97.5% | 70.9% | 5105 |
| 5901 | 40 | 12 | 4 | 8 | 90.9% | 76.9% | 2791 |
| 5902 | 38 | 14 | 2 | 10 | 95.0% | 73.1% | 3246 |
| 5903 | 39 | 14 | 3 | 8 | 92.9% | 73.6% | 4777 |
| 5904 | 43 | 12 | 1 | 8 | 97.7% | 78.2% | 3852 |
| 5905 | 42 | 12 | 2 | 8 | 95.5% | 77.8% | 3663 |
| 5906 | 42 | 12 | 2 | 8 | 95.5% | 77.8% | 6052 |
| 5907 | 42 | 12 | 2 | 8 | 95.5% | 77.8% | 2937 |
| 5908 | 39 | 16 | 1 | 8 | 97.5% | 70.9% | 3228 |
| 5909 | 41 | 14 | 1 | 8 | 97.6% | 74.5% | 2469 |
| **Pooled** | **405** | **134** | **19** | **82** | **95.5%** | **75.1%** | **38,120** |

Each session contributed 64 windows. Pooling uses counts across all seeds. Precision divides hits by hits plus false alarms. Recall divides hits by hits plus misses. Overall agreement was 487/640 (76.1%). The median first alert delay was 90 simulated seconds in each session, including false alarms. Shortages took 10 seconds from eligibility and other detections took 90. Misses have no recorded delay.

All ten sessions completed. A second run in the full verification suite reproduced every session and pattern count and the same detection digest. No duplicate episodes or unmatched alerts appeared. The application restarted once per session at simulated second 900. Repeating the scan at that instant preserved the scored alert records. All 40 cutoff episodes closed. Credit conservation, journal balances, cash and position reserves and both sides of collateral passed before and after freeze in every session.

Local elapsed times above cover the first run from sealed input through schema cleanup, including application startup and restart. They exclude offline scoring and compilation. Only 60 markets share a schema at once. These times do not establish concurrent capacity, scanner latency in production or live response times.

## Investigation

| Condition | Hits | Misses | False alarms | Quiet |
| --- | ---: | ---: | ---: | ---: |
| Shortage | 80 | 0 | 0 | 40 |
| Withdrawal | 200 | 80 | 0 | 40 |
| Slippage | 104 | 54 | 0 | 2 |
| Waiting | 21 | 0 | 19 | 0 |

The [scanner](../src/main/java/com/projectforecast/web/LiquidityAlerts.java) and [replay schedule](BLIND_REHEARSAL.md#reviewer-preparation) explain four distinct failure modes.

- **Distributed cost, 54 misses.** The script marks total adverse cost of at least 12 credits as material. The scanner requires both 15 credits and an average of three credits per share. For size *n*, one share fills at the best price and the remaining *n* − 1 incur the step. All 40 fixed three-credit steps cost at least 12 in total and average less than three. All 40 paired four-credit steps triggered. The other 14 misses split evenly between variable sweeps and sweeps overlapping a pull. Across all 54 misses the price step was one credit in six cases, two in two cases and three in 46 cases. All 40 overlapping pulls still triggered.
- **Missing observations, 40 misses.** The test removes the 600 and 900 second samples. At 900 the last sample is stale, so the scanner skips the pull at 810. At 1200 that pull has aged out of the five-minute window. All 40 paired recovery cases with intact samples triggered at 900 before replenishment. This is an injected outage.
- **Worse bid replacements, 40 misses.** Equal quantity returns ten seconds after the pull at a lower price. Aggregate bid depth recovers, but a seller at the original limit loses all executable depth. All 40 same-price replacements correctly stayed quiet. All 40 outright and 40 split pulls triggered. An operator study should distinguish price-specific loss from aggregate withdrawal.
- **Waiting bids, 19 false alarms.** A lone untouched best bid qualifies without an opposing quote. All 40 bids alerted. The script calls the 19 below 43 credits benign. This proxy cannot establish trader intent. Excluding the entire waiting family leaves 384 hits, 134 misses and no false alarms over 600 windows, for 100% precision and 74.1% recall in that subset.

## Reproduction and limits

Use the [local CI setup](CI.md#local-reproduction) with a fresh database and no moderator session variables. Normal verification includes [LiquidityStressTest](../src/test/java/com/projectforecast/web/LiquidityStressTest.java). To run just this benchmark with the database up, use the following command.

```sh
MAVEN_ARGS=-Dtest=LiquidityStressTest ./local/with-db.sh verify
```

Inspect the `STRESS` lines for each seed, the pooled totals and the pattern breakdown. Seeds 5900–5909 each generate four blocks of 15 markets and shuffle the combined rows. Each outcome has two blocks. Within each block the 13 existing patterns share price, size and step. Two extra sweeps hold size and price fixed. Each overlap contributes two labels. Parameter draws span 20–65 credits, 5–20 shares and steps of 1–15 credits. Related cases within a block are paired controls, so 600 markets do not represent 600 independent draws.

The test seals the [scripted labels](../src/test/java/com/projectforecast/web/BlindRehearsalTest.java) before trading and verifies the frozen snapshot with the [offline scorer](../src/test/java/com/projectforecast/web/RehearsalScore.java). It checks the SHA-256 digest of plans, labels and sorted matching alert seconds per window in seed order. The expected value is `94adf95d1163675596e261ba39bab89d1313fbe8fdeac3adb523672b527a6d3f`. Wall times, absolute timestamps, generated IDs and private credentials are excluded. Investigate changes against the individual windows before revising this baseline.

Keep the [independent operator exercise](BLIND_REHEARSAL.md#roles-and-isolation) pending. Use fresh privately labelled books to test these explanations before considering any threshold or collection changes. The smaller automated baseline uses a different case mix and cannot establish a trend.
