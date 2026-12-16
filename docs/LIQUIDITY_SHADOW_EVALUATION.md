# Offline liquidity shadow evaluation

## Protocol fixed before the holdout

The initial design paired the 5900–5909 corpus with seeds 6000–6009 in separate disposable PostgreSQL schemas. Each session has 60 synthetic markets. Reuse the actual exchange, fixed five-minute scanner, restart, repeated scan, sealed labels and offline scoring. Require the original 600-market digest and accounting checks. Keep all experimental logic on the test classpath. It cannot create alerts or influence blind reviews.

Compare these preselected alternatives on the same evidence. Keep shortage and unrelated findings from the frozen scanner output. Each cost alternative replaces the slippage decision. Use exact integer credits and quantities.

- **Total** requires 15 adverse credits in the last five minutes.
- **Average** requires at least three adverse credits per executed share.
- **Size** requires 15 adverse credits and at least two per share.
- **Depth** uses fresh samples and adds a withdrawal when at least five shares and at least half the pre-pull executable quantity disappear at the original limit. Distinguish same-price replenishment from lower bids.
- **Gap** uses the same depth test on command evidence only when the latest sample is stale. A missing bucket alone cannot establish withdrawal or recovery.
- **Context** retains a waiting alert only with an opposing quote within four credits or a recent fill. Flag ambiguous intent separately.
- **Combined** applies Total, Depth, Gap and Context together. The **Keep waits** variant applies the same three detection changes and keeps the scanner’s waiting decisions.

For holdout labels use cost of at least 12 credits, loss of at least five executable shares at the original limit at scan time, and scripted intent for waiting cases. Count ambiguous waits in the mechanical comparison only. Seal before replay. Include partial and multiple replacements, three-level fills, overlapping pull and sweep, one and two missing buckets, recovery one second before and after a scan, quiet controls and differing wait contexts. Keep candidate inputs free of labels, scenario names and future events.

Compare per-suite hits, misses, false alarms, quiet windows, median simulated delay, additional hits, lost hits, new and removed false alarms, duplicates and unmatched episodes. Require repeatable per-window results, unchanged accounting and zero extra or unmatched episodes. Treat 95% precision and 90% recall as exploratory targets. Publish failures as well as gains. Human validation remains pending and detector thresholds, collection, escalation and trading remain unchanged.

### Protocol correction before the scored holdout

The initial 6000–6009 run failed the zero-unmatched check with 40 unexpected scanner episodes. Its plan scored the withdrawal at second 900 but omitted the second condition on the restored bids. A bid restored at 899 qualifies for waiting at 1199. We added a separate window from 1199 through 1200 and applied the same scripted price split as the original wait fixture (below 43 benign, otherwise material, excluded from human accuracy). All candidate rules and scanner settings stayed fixed. A diagnostic replay confirmed four additional waiting episodes per session, all at second 1200. The existing proxy assigned 17 material and 23 benign labels. We excluded those seeds from the reported comparison and used fresh 6010–6019 draws with the corrected schedule. The scenario families are shared, so only the parameter draws are held out.

## Results on 16 December 2026

The scored comparison covers 1,200 synthetic markets in 20 sessions. The original suite has 640 windows. The new suite has 680 because 40 markets combine withdrawal and slippage and another 40 combine withdrawal and a subsequent wait. Holdout results are the main comparison. The distribution of scenarios differs between suites.

Neither combined method met both research targets on the holdout. Keeping all waiting alerts missed nine material windows but retained all 73 scripted false alarms. Applying the context filter suppressed those 73 and also lost 47 scripted hits. Both variants passed both targets on the older suite. Treat the difference as evidence of sensitivity to case mix.

No candidate added a new false alarm. All methods recorded zero duplicate and zero unmatched episodes in the scored suites. Median first alert delay was 90 simulated seconds in every row. Delays include false alarms and exclude misses. The earliest detection time stayed the same for every retained hit. The tables show additional and lost material hits relative to the scanner.

### Holdout, seeds 6010–6019

| Method | Hits | Misses | False alarms | Quiet | Precision | Recall | Gained | Lost |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Scanner | 282 | 144 | 73 | 181 | 79.4% | 66.2% | 0 | 0 |
| Total | 308 | 118 | 73 | 181 | 80.8% | 72.3% | 26 | 0 |
| Average | 282 | 144 | 73 | 181 | 79.4% | 66.2% | 0 | 0 |
| Size | 292 | 134 | 73 | 181 | 80.0% | 68.5% | 10 | 0 |
| Depth | 351 | 75 | 73 | 181 | 82.8% | 82.4% | 69 | 0 |
| Gap | 322 | 104 | 73 | 181 | 81.5% | 75.6% | 40 | 0 |
| Context | 235 | 191 | 0 | 254 | 100.0% | 55.2% | 0 | 47 |
| Combined | 370 | 56 | 0 | 254 | 100.0% | 86.9% | 135 | 47 |
| Keep waits | 417 | 9 | 73 | 181 | 85.1% | 97.9% | 135 | 0 |

### Original baseline, seeds 5900–5909

| Method | Hits | Misses | False alarms | Quiet | Precision | Recall | Gained | Lost |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Scanner | 405 | 134 | 19 | 82 | 95.5% | 75.1% | 0 | 0 |
| Total | 453 | 86 | 19 | 82 | 96.0% | 84.0% | 48 | 0 |
| Average | 405 | 134 | 19 | 82 | 95.5% | 75.1% | 0 | 0 |
| Size | 449 | 90 | 19 | 82 | 95.9% | 83.3% | 44 | 0 |
| Depth | 445 | 94 | 19 | 82 | 95.9% | 82.6% | 40 | 0 |
| Gap | 445 | 94 | 19 | 82 | 95.9% | 82.6% | 40 | 0 |
| Context | 384 | 155 | 0 | 101 | 100.0% | 71.2% | 0 | 21 |
| Combined | 512 | 27 | 0 | 101 | 100.0% | 95.0% | 128 | 21 |
| Keep waits | 533 | 6 | 19 | 82 | 96.6% | 98.9% | 128 | 0 |

## What changed in the holdout

- **Executable depth** added 69 detections. All 40 multi-order replacements below the original bid and 29 partial replacements crossed the loss boundary. All 40 same-price split replacements stayed quiet. The other 11 partial replacements lost fewer than five executable shares.
- **Sampling gaps** accounted for 40 additional detections. Losing the two latest samples made the scanner skip the pull. Commands still recorded the cancellation. With only one bucket missing the prior observation was exactly 300 seconds old, so the scanner still detected the withdrawal. At the next scan, observations resumed for all 80 markets. Restored sampling alone says nothing about restored liquidity.
- **Execution costs** added 26 detections under Total, including 15 two-level sweeps, four three-level sweeps and seven sweeps that coincided with a withdrawal. Size gained ten. Average produced no changes. Nine misses remained under Keep waits because the script calls costs of 12–14 credits material while Total requires 15.
- **Waiting context** removed 40 parked, 17 ordinary and 16 restored bid false alarms. It also suppressed 23 ordinary and 24 restored bids labelled material by price. The 40 active cases retained a recent fill. Wide quotes generated no waiting alerts. No independent evidence of intent was available. Perfect scripted precision here is compatible with losing every material lone bid that lacks context.

With the 200 waiting windows excluded, the scanner found 195 of 339 material holdout windows (57.5%). Both combined methods found 330 of 339 (97.3%). Neither raised false alarms on the other 141 benign windows. This sensitivity check isolates the assumptions about intent. The scripted labels closely resemble the experimental price and cost rules, and the two-bucket outages are artificial.

## Decision

Keep all eight alternatives offline. Prioritize a blind comparison of original-limit losses, missing samples and distributed execution costs. Have independent reviewers adjudicate waiting evidence without the price proxy. Do not expose these scores or candidate findings to operators during the [blind exercise](BLIND_REHEARSAL.md#roles-and-isolation). Human accuracy, live performance, production capacity and operational approval remain unverified.

## How to reproduce

Follow the [local CI setup](CI.md#local-reproduction). With the isolated database up, use normal verification or the focused command below.

```sh
MAVEN_ARGS=-Dtest=LiquidityStressTest,LiquidityShadowBenchmarkTest,LiquidityShadowEvaluatorTest ./local/with-db.sh verify
```

Inspect the `SHADOW` lines for coverage, per-method results, changes grouped by fixture and digests. The [baseline test](../src/test/java/com/projectforecast/web/LiquidityStressTest.java) retains the [PR #59 digest](LIQUIDITY_STRESS.md#reproduction-and-limits). The [holdout generator](../src/test/java/com/projectforecast/web/LiquidityShadowBenchmarkTest.java) uses four blocks of 15 markets per session, two blocks per outcome, with prices 24–60, quantities 5–20 and steps 1–6. Each suite uses its own market ID namespace. Both run sequentially in groups of 60, with one restart and repeated scan per session.

The [evaluator](../src/test/java/com/projectforecast/web/LiquidityShadowEvaluator.java) reads orders, fills and samples from the actual exchange at seconds 900 and 1200 before each scan. The fixture schedules have no earlier eligible event. The query runs on the test thread while trading is paused. A withdrawal is a cancelled bid at a single original price. Executable depth includes remaining bids at that price or higher. This calculation assumes the cancelled bids at the original limit were already resting before the first cancellation and no intervening fills consumed survivor depth. All sweeps are incoming buys. Cost is the sum of filled quantity times the difference from the best execution in that command. No fees or floating-point money calculations are involved. The shadow methods change only the indicated decisions in memory and share unchanged scanner findings.

The [report](../src/test/java/com/projectforecast/web/LiquidityShadowReport.java) scores the same sealed windows for all methods. Market, outcome, incoming side, rule and inclusive time must match. Precision is hits divided by hits plus false alarms. Recall is hits divided by hits plus misses. Gains and losses compare material windows directly against the scanner. Each suite digest covers seeded plans, captured evidence, labels and per-method detection seconds, excluding generated IDs and wall time. The CLI and interactive replay reject shadow-only patterns.
