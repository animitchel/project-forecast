# Internal device review

Use fictional accounts and virtual credits only. This is a moderated internal exercise. No external recruitment, real funds or prizes. Record actual observations in a private copy of the [worksheet](DEVICE_OBSERVATIONS.md). Leave untested combinations marked untested.

## Prepare a fresh run

Use a clean dedicated checkout of the candidate, with no existing `.forecast-local` folder, and an unused Compose project name and ports. Use the same checkout, project and credentials for the second session. Never reset a shared database. Select the [project runtimes](../README.md#select-the-project-runtimes) in both terminals.

In the first terminal at the repository root, replace the example project suffix for each fresh run. Use a clean environment with no custom Spring or database overrides.

```sh
export COMPOSE_PROJECT_NAME=forecast-device-001
export FORECAST_DB_PORT=55442 FORECAST_API_PORT=8089
unset FORECAST_DB_URL FORECAST_DB_ENV_FILE FORECAST_ACCOUNTS_FILE FORECAST_PILOT_REHEARSAL
./local/check-runtimes.sh &&
  ./local/with-db.sh up &&
  ./local/with-db.sh verify &&
  ./local/with-db.sh migrate &&
  ./local/with-db.sh web
```

In the second terminal at the repository root, use the same API port. The worksheet copy command preserves an existing file.

```sh
umask 077
cp -n docs/DEVICE_OBSERVATIONS.md .forecast-local/device-review.md
cd web
npm ci && FORECAST_API_PORT=8089 npm run review:device
```

The command builds the client and checks the anonymous local pilot description before starting the preview. If the API is unreachable, enrollment is open, the pilot is configured or the port is occupied, stop and check the settings. This is a startup check. Stop the preview before restarting or changing the API. Never pass database credentials to the frontend.

## Connect a device

Use a trusted internal test device. On the Mac, open `http://127.0.0.1:4173/` in a private test profile. Check that the page shows the virtual exchange. Use [separate profiles and local accounts](../README.md#run-the-local-browser-exchange) for staff and each trader. Keep staff and MFA on the Mac. Enter only Bob's generated fictional credentials on the participant device and decline password saving.

For iPhone or Android, use an existing authorised private connection with **local port forwarding on the phone**. For example, use a managed SSH client with a verified Mac host key and a restricted forwarding account. Use the following forwarding settings.

| Setting | Value |
| --- | --- |
| Device listener | 127.0.0.1, port 4173 |
| Destination as seen from the Mac | 127.0.0.1, port 4173 |
| Direction | Local, from phone to Mac, one TCP port only |
| Browser on phone | http://127.0.0.1:4173/ |

Do not enable remote login for this exercise, share a shell account, expose the API or database, bind to all interfaces or use a public relay. Without a suitable private connection, mark the phone pass blocked and proceed on the Mac. Check the connection stays active when switching to the browser. Verify the page cannot reload with the forward stopped, then reconnect before testing. Do not enter credentials if a different service answers. Never change network settings during a pending trade.

## Moderator setup

1. Check that Alice and Bob each have 1,000 available and zero reserved. Sign out of Bob's profile before the timed pass. Set up the phone and assistive technology before creating the timed market.
2. As market-author choose **Start from a synthetic scenario**. Create the four drafts below with the standard terms. Allow enough time for the review before cutoff. If changing a cutoff also check its evidence deadline. A different market-reviewer checks and opens each one. Create Economics last.
3. On the Economics market, Alice mints one pair for 100 and lists one YES at 60. Confirm the offer is resting. Keep the other markets empty. Do not show the answer key to the participant.

| Category | Fictional question |
| --- | --- |
| Sports | Will Palm United win the Coast Cup? |
| Entertainment | Will Sunrise win best short film? |
| Politics | Will Cedar win the Island Assembly vote? |
| Economics | Will the Lagoon index reach 125? |

## Read aloud, one task at a time

Start after Bob signs in. Avoid naming controls or pointing to shortcuts. Use the timing rules in the worksheet.

1. Find the Lagoon index question and tell me when trading closes.
2. You want two YES shares at up to 70 credits each. Explain what you expect to happen, then submit once.
3. Find what has not filled. Explain what you would recover by cancelling it, then cancel the remainder.
4. After the proposal appears, find the source and the challenge deadline. Ask for a check of the bulletin time and confirm your challenge is awaiting a decision.
5. After settlement, find how much you received and how much you gained or lost overall. Explain the difference.

## Moderator answer key and return session

| Checkpoint | Bob available | Bob reserved | Alice available |
| --- | ---: | ---: | ---: |
| Before Bob trades | 1,000 | 0 | 900 |
| One filled at 60, one waiting at 70 | 870 | 70 | 960 |
| Remainder cancelled | 940 | 0 | 960 |
| Final YES, both redeemed | 1,040 | 0 | 960 |

At cutoff, the resolver records a fictional first Lagoon bureau bulletin of 127 with an unambiguous time after cutoff and before the evidence deadline. A separate reviewer checks and publishes it. After task 4, independently check the timestamp and record a reasoned decision. If the challenge is upheld, follow the replacement process and restart the window. Never force the expected outcome.

Wait the full 48 hours from publication. Use the same local setup for the return session. If stopped, restore the original environment, run `./local/with-db.sh up` and `./local/with-db.sh web` in sequence, then restart the preview. Sign back in. The reviewer may finalise only after the deadline and resolution of challenges. Check the decision, receipts and market performance. For a confirmed YES, Bob receives 100 and nets +40. Alice receives zero on NO and nets −40. No grants enter the result.

Stop for an unexpected write, duplicate order, balance discrepancy, disclosure or wrong account. Do not resubmit an uncertain order with a new key. Use the existing same-request recovery and reconcile history before continuing. Record the blocker, reproduce with synthetic data, and retest fixes on the affected device.

## Close and report

Sign out of every profile. Stop the private forward, close private tabs, stop the preview and API with Ctrl+C, then use `./local/with-db.sh stop` with the original Compose project. Keep the worksheet and credentials private. Report only de-identified findings and retests. The [R6 review](PILOT_RELEASE_CHECKLIST.md#gates-and-sign-off) also requires enrollment and support evidence from a [separate rehearsal](STAGE_4_PILOT_READINESS.md). This run cannot authorise a pilot.
