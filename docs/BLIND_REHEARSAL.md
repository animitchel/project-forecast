# Blind liquidity rehearsal

15 December 2026 · Internal, synthetic virtual credits only

The exercise replays 20 simulated minutes, then gives an MFA operator up to one real hour to review the evidence. It measures detection and retrospective investigation. It cannot measure live response to a changing market. The normal server has no rehearsal controller. No pilot enrolment, payments, external notifications or automatic intervention.

## Automated baseline

Use the [local verification setup](../README.md#select-the-project-runtimes) and run `./local/with-db.sh verify`. Search for `BLIND Detector`. [BlindRehearsalTest](../src/test/java/com/projectforecast/web/BlindRehearsalTest.java) uses seed 58, two fully funded synthetic actors per book, the actual trading engine, a fresh schema and a controlled test clock. Five observations cover seconds 0 through 1200. It restarts the application after second 900, repeats the scan and checks journal, collateral and reserves before and after review. The gap simulation removes two buckets in the disposable schema. The automatic manifest uses a zero revision sentinel. Use the surrounding build revision for provenance.

| Book family | Books | Scripted exercise |
| --- | ---: | --- |
| Ordinary | 6 | Tight quotes with partial execution |
| Shortage | 5 | Empty books and changing categories with one side missing |
| Withdrawal | 6 | Single and split pulls, same-price and worse-price replacements |
| Execution | 6 | Two-level sweeps with varying impacts |
| Wait | 5 | Resting bids with scripted intent |
| Overlap | 4 | Withdrawal and slippage on the same market |
| Gap | 4 | Missing observations during cancellation |
| Recovery and closure | 4 | Replenishment or cutoff after a detected pull |

The 40 books yield 44 labelled windows. The local run produced 28 hits, eight misses, one false alarm, seven quiet windows, zero extra episodes and zero unmatched alerts. Precision was 96.6%, recall 77.8% and median first detection delay 90 simulated seconds. Four misses involved missing observations, two involved worse replacements and two involved distributed costs. A waiting bid generated the false alarm. The automatic labels treat sweep impact of at least 12 credits as material. The wait labels use a price split as a scripted proxy for intent and are excluded from human accuracy. No person was scored. These are regression fixtures, not independent performance estimates.

## Roles and isolation

- **Independent reviewer** creates fresh books and labels every eligible window before execution. Keep the salted answer key and original seal on a separate reviewer-controlled device or account. Never place the key in the checkout, web root, operator directory, build environment or CI.
- **Moderator** receives the sealed session directory without the key, checks the revision and seal, runs the replay, records the freeze digest separately and supervises the operator. Use a clean checkout on a trusted local computer with an isolated database. Keep private files outside the checkout on an owner-only filesystem.
- **Operator** uses only the browser and their own disposable MFA credentials. Give them the operator brief below without the plan, labels, logs, filesystem access or implementation details. Anyone with the moderator's filesystem access can see the plan. The digest detects changes against a separately held original. It provides no encryption or proof of reviewer independence.

## Reviewer preparation

Build the test classes with the repository checks first. The commands assume a POSIX shell and the selected JDK. Use different private directories for the answer file and the session. The generated plan is a starting point. A different seed alone does not establish independence. Revise parameters and labels before sealing.

```sh
umask 077
private=$(mktemp -d)
session=$(mktemp -d)/run
cp58=target/test-classes:target/classes
java -cp "$cp58" com.projectforecast.web.RehearsalBook 715 > "$private/plan.csv"
openssl rand -hex 32 > "$private/answers.csv"
```

Edit both CSV files privately. Use UTF-8, no headers, blank lines, quoting or embedded commas. The answer file must retain its random 64-character lowercase hex first line. Each plan row has six fields. Use one to 60 distinct IDs of the form `book-123`, outcome YES or NO, pattern, price 20–65, size 3–20 and step 1–15. Each answer row after the nonce has nine fields. Provide a unique ID, market, outcome, affected incoming side (BOOK for shortage), rule, inclusive first and last eligible seconds within 0–1200, MATERIAL or BENIGN and Y or N for whether a human can reasonably adjudicate it. Cover every book and every expected condition. Do not overlap intervals for the same market, outcome, side and rule.

Illustrative plan and corresponding label, excluded from independent assessment:

```text
book-701,YES,PULL,35,7,3
case-01,book-701,YES,SELL,WITHDRAWAL,1110,1200,MATERIAL,Y
```

[Available patterns](../src/test/java/com/projectforecast/web/RehearsalBook.java) have fixed schedules. Use the event times and the intended materiality criteria to set the answer windows.

| Pattern | Schedule in seconds |
| --- | --- |
| TIGHT | Bid, ask and partial execution at 1110 |
| EMPTY, MIXED | First activity at 590. MIXED withdraws at 780 and returns at 1110. Assess SHORTAGE on BOOK at 1200 |
| WAIT | Bid at 810, eligible for WAITING on BUY at 1110 |
| PULL, SPLIT, REPLACE, WORSE | Cancel bids at 1110. Replacements arrive at 1120 at the old price or lower by step. Assess WITHDRAWAL on SELL |
| SWEEP | BUY executes one share at price and the remainder at price plus step at 1110. Assess SLIPPAGE |
| BOTH | Score both SELL withdrawal and BUY sweep at 1110 |
| GAP, RECOVER, CLOSE | Cancel at 810. GAP lacks the 600 and 900 observations. RECOVER restores depth at 1110. CLOSE reaches cutoff at 1100 and closes at 1110 |

```sh
java -cp "$cp58" com.projectforecast.web.RehearsalScore seal \
  "$private/plan.csv" "$private/answers.csv" "$session" "$(git rev-parse HEAD)"
```

Record the printed SHA-256 seal independently. Transfer only the newly created session directory containing `manifest` and `plan.csv` to the moderator privately.

## Moderator run

Set `session` to the absolute session directory and `seal` to the independently recorded value. Use a unique Compose project, credential file and unused loopback port. Keep this terminal open. Maven clean verification rebuilds the local test classes. Do not run another build in that checkout during the exercise.

```sh
umask 077
export COMPOSE_PROJECT_NAME=forecast-rehearsal-$(date +%s)
export FORECAST_DB_ENV_FILE="$session/database.env"
export FORECAST_DB_PORT=55559
./local/with-db.sh up
FORECAST_BLIND_DIR="$session" FORECAST_BLIND_SEAL="$seal" \
  MAVEN_ARGS=-Dtest=BlindRehearsalTest ./local/with-db.sh verify
```

Wait for the ready message. In another terminal run `cd web && npm ci && npm run dev`. The test API uses loopback port 8080. Provision only the pilot-operator password and authenticator from the private `accounts.properties` file. Never share the file. Keep the answer key on the reviewer side.

### Operator brief

Open [the local rehearsal](http://127.0.0.1:5173/?rehearsal=1). Sign in as the MFA operator. Inspect every replay market, including quiet intervals. Check the investigation report for active and historical alerts. Acknowledge each case, record evidence and classify it before completing review. Use insufficient evidence when intent is unknowable. Record suspected unalerted conditions separately with the incident's replay second, affected incoming side, confidence and concise fictional evidence. Use the event time rather than the later time of discovery. Avoid personal data. Tell the moderator when all reviews and corrections are finished.

### Freeze and score

Stop editing. From another terminal with the same session path, run `touch "$session/freeze"`. The runner stops accepting observations, closes the application, checks balances, writes the snapshot and drops the isolated schema. Record the printed freeze digest before revealing the answer key. Stop the frontend and run `./local/with-db.sh stop` with the same Compose variables. Keep the database volume paired with its private credentials. If interrupted or timed out, discard the incomplete exercise and start a new independently sealed run. Observations are held in memory until freeze. Never edit or reuse a started session.

Return only `plan.csv`, `manifest` and `frozen.csv` to the reviewer after successful verification. Exclude credential files. The snapshot contains synthetic observation text encoded in Base64, which is readable, and classification and timing summaries. It excludes account identities, raw review rationale and trader information. Use the original seal and separately recorded freeze digest on the reviewer side.

```sh
java -cp "$cp58" com.projectforecast.web.RehearsalScore score \
  "$session" "$private/answers.csv" "$seal" "$frozen" > "$private/report.txt"
```

[Scoring](../src/test/java/com/projectforecast/web/RehearsalScore.java) matches the earliest alert per eligible window. Extra episodes and unmatched alerts appear separately. Inspect all unmatched alerts before drawing conclusions. Precision and recall use labelled windows only. Silent discoveries count once per missed material window with at least one matching note. The report lists note counts, including observations outside labelled windows. Correct means confirmed for material incidents and expected or false positive for benign ones. The denominator is completed first alerts marked adjudicable. Inconclusive decisions are reported separately and do not earn credit. Review coverage includes all episodes. Evidence coverage measures completed reviews citing a source other than a gap. Acknowledgement delay starts at rehearsal readiness, review duration at acknowledgement and detection delay at eligibility. Medians use the lower middle whole-second observation. The general live dashboard uses alert opening for acknowledgement, which includes replay age.

Freeze the baseline before considering threshold or escalation changes. The suggested engineering targets are provisional. Report misses, disagreements, evidence limitations, incomplete work and timing alongside the rates.
