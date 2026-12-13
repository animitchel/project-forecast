# Internal observation worksheet

Blank template. Copy locally using the [review instructions](DEVICE_REVIEW.md). Never commit completed sheets. No names, exact device identifiers, credentials, network addresses, screenshots, raw logs or personal details.

## Coverage

Record the candidate commit, date, browser family and major version, device class, input method and connection profile. Use one task table per pass. Keep automation separate.

| Pass | Suggested conditions | Status | Blocker or limitation |
| --- | --- | --- | --- |
| iPhone | Safari, touch, then VoiceOver | Untested | |
| Android | Chrome, touch, then TalkBack | Untested | |
| Mac | Keyboard only, then VoiceOver | Untested | |
| Constrained connection | Repeat on a controlled slow connection and record the profile | Untested | |

## Timing and observations

Set these provisional internal targets before testing. These are hypotheses, not release thresholds. Start when the prompt ends and the task is available. Stop at the visible result or correct explanation. Include loading time. Exclude waiting for cutoff, publication and settlement. Mark assisted, blocked or failed attempts separately. Never enter a missing time as zero.

| Task | Target | Seconds | Completed unaided? | Mistakes or help | Observed result |
| --- | --- | --- | --- | --- | --- |
| Locate market and cutoff | Under 15 s | | | | |
| Place first order and see status | Under 60 s | | | | |
| Explain release and cancel remainder | Under 20 s | | | | |
| Find deadline, challenge and check pending state | Observe | | | | |
| Locate payout receipt | Under 20 s | | | | |
| Explain payout versus net result | Observe | | | | |

Check focus order, visible focus after navigation, announcements, table labels, touch accuracy, clipping, error recovery and whether shortcuts were discovered unprompted. Record any incorrect balances, duplicate writes or unrecoverable failures individually. Target zero for each. Stop immediately for safety or accounting concerns.

## Findings and retests

Critical means an unintended write, wrong balance or disclosure. High means a blocked task. Medium means assistance was needed. Low means friction without blocking completion.

| Finding | Severity | Reproduction and expected result | Actual result | Fix reference | Retest build and outcome |
| --- | --- | --- | --- | --- | --- |
| | | | | | |

Summary by condition: attempts, unaided completions, assisted completions, failures, blockers, timing range, open defects and next action. Do not generalise from one session or count synthetic activity as demand.
