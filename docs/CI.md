# Continuous integration (internal demo)

Approved scope: verify the existing internal demo on clean GitHub-hosted Linux runners; do not deploy, publish artifacts, access production systems, or merge anything.

## Requirements and acceptance criteria

- Use the reviewed Java patch for both the Java launcher and Maven, and the reviewed Node patch for the frontend. Check the active versions before CI starts PostgreSQL. Reject mismatches locally before a wrapped build or browser test, and reject incompatible Node versions during frontend installation. Database teardown must remain possible without either runtime. Verify mismatch handling and run the full isolated suite on the selected versions.
- Run on pushes to `main` and `aniM/**`, and pull requests targeting `main`. Check the ordinary pull-request merge candidate, not a privileged `pull_request_target` event. Cancel superseded runs of the same ref; keep the branch and PR checks independent.
- Set up Java 25 and Node.js 24, start an isolated disposable PostgreSQL 18 Compose project, wait for its health check, run the existing Maven build and integration suite including the restore drill, then perform a locked frontend dependency install, build and Chromium end-to-end suite. Fail if any check fails. Always attempt to tear down the run's Compose project and volume after database startup was attempted. Use a finite job timeout.
- Use read-only repository permission, no persisted checkout credential, and official setup actions pinned to verified commit SHAs. Cache dependencies only, not generated credentials, compiled output, browser recordings or database data. No repository secrets, deployment credentials, real-money features or external enrollment are introduced. Do not upload test artifacts (which may include synthetic account or one-time code material).
- Show results in the GitHub Actions job and step logs. A successful run is engineering verification, not launch or legal sign-off. Branch protection is a separate repository decision; the workflow must not modify it.
- Validate the workflow structure and run its underlying commands against a fresh disposable local database; confirm the matching GitHub Actions commit/run if accessible. Distinguish provider results from local runs.

## Runtime maintenance

Verified 12 December 2026 against the [Temurin release](https://github.com/adoptium/temurin25-binaries/releases/tag/jdk-25.0.5.1%2B2) and [Node security release](https://nodejs.org/en/blog/vulnerability/december-2026-security-releases). Update the Java release in `.java-version` and the exact build in the workflow together. The pinned [Temurin installer](https://github.com/actions/setup-java/blob/d1374f8ac74474200d16ef8ecee22c7ae7a51880/src/distributions/temurin/installer.ts) represents 25.0.5.1+2 as `25.0.5+1.2`. Local checks compare the Java release, allowing different vendors and builds. The compiler target remains Java 25.

Update `.nvmrc`, the frontend engine constraint and its lockfile together. The frontend uses strict engine checking. Node used internally by GitHub Actions is managed separately. After any update, check that mismatched runtimes are rejected, rerun the suite and verify the selected versions in the hosted log.

## Local reproduction

Follow the [runtime setup](../README.md#select-the-project-runtimes). From the root of a fresh local test checkout, choose an unused port and unique Compose project name (do not reuse a project that holds data you want to preserve):

```sh
./local/check-runtimes.sh
export COMPOSE_PROJECT_NAME=forecast-ci-local
export FORECAST_DB_PORT=55433
./local/with-db.sh docker compose up --build -d --wait db
FORECAST_RESTORE_DRILL=1 ./local/with-db.sh mvn -B -ntp clean verify
cd web
npm ci
npx playwright install chromium --only-shell
npm run build
../local/with-db.sh npm test
cd ..
./local/with-db.sh docker compose down --volumes --remove-orphans
```

Plain build logs show the upstream PostgreSQL index digest. CI also records the running container's derived image identity and platform. Never print the full container configuration. See [database image maintenance](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image).

Only remove volumes for that expressly disposable test project. On Linux CI, Playwright also installs its browser system dependencies. The wrapper creates ignored per-checkout database credentials; set FORECAST_DB_ENV_FILE to a unique absolute owner-only path for each concurrent database project, and use the same path through teardown. No credentials need to be added to the repository. If a run fails, inspect the failing step and reproduce it in a clean test checkout; do not weaken a test or an eligibility gate to obtain a passing result.

Pinned action releases verified 11 December 2026: [checkout v7.0.1](https://github.com/actions/checkout/releases/tag/v7.0.1), [setup-java v6.3.0](https://github.com/actions/setup-java/releases/tag/v6.3.0), [setup-node v7.2.0](https://github.com/actions/setup-node/releases/tag/v7.2.0). Review new releases and update their immutable commit pins explicitly; do not replace them with moving tags.
