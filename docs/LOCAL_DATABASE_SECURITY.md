# Local database authentication and permissions

Accepted internal scope, 11 December 2026. Owner: Mitchel Ani. Only the disposable fictional-data environment is in scope.

## Requirements and acceptance

- Require authenticated TCP access using SCRAM for both application and migration roles; preserve host loopback binding and reject TCP administrator access.
- Generate independent random credentials in a private ignored file without printing or committing them. Fail closed on missing credentials; reuse the same file for startup, tests, restart and teardown.
- Run Flyway as the non-superuser schema owner, and normal JDBC queries as a non-owning runtime role. Grant only the required reads, inserts, sequence usage and mutable columns; deny schema/object creation, role escalation, deletion, truncation and alteration of historical records or triggers. PostgreSQL row locks require UPDATE on at least one column; the append-only support case trigger remains effective for lock-only privileges.
- Preserve transaction locking, one-time credits, synthetic audience restrictions, recovery, independent review, reconciliation and settlement. Do not change real-user eligibility, release gates or payments.
- Validate failed missing/incorrect-password connections, valid role access, denied runtime DDL and history mutations, and ordinary virtual trading. Run the full isolated integration, restore and browser suites.
- Pin the PostgreSQL 18.7 multi-platform base and the signed Debian security snapshot. Use a listed archive timestamp that reproduces the reviewed InRelease bytes on a cold build. Apply only the reviewed package updates. Verify the resulting Linux AMD64 and ARM64 images against the same advisory database as the base, preserve existing secure volumes and log the running image identity in CI without exposing environment variables.

## Run and maintain safely

From the repository root, with OpenSSL, Docker Compose and Java 25:

```sh
./local/with-db.sh up
./local/with-db.sh verify
./local/with-db.sh migrate
./local/with-db.sh web
```

The wrapper uses `.forecast-local/database.env` (0600); do not display, change, delete, commit or share that file. The local workstation user and Docker administrator are trusted; they can access local credentials and data. For a concurrent disposable project, set COMPOSE_PROJECT_NAME, FORECAST_DB_PORT and FORECAST_DB_ENV_FILE to unique values (use an absolute path for the credentials file) before startup and reuse them until teardown. The wrapper rejects missing/invalid credential fields and unsafe file mode. It does not execute the credential file as shell code. Do not print resolved Compose config or container environment. A lost credential file requires deliberate administrator recovery or a new disposable database, not silent rotation.

- `forecast_admin`: container-local administrator via Unix socket only; used for initialization and isolated restore drill.
- `forecast`: authenticated migration owner; creates schemas and Flyway-managed objects. Only migration and deliberately privileged test setup/cleanup should use it.
- `forecast_app`: authenticated JDBC runtime, with explicit grants in V11 and no migration/schema ownership. The normal application starts with Flyway disabled after a separate migration command. This limits accidental inheritance. Processes running as the workstation owner can still read the credential file. Public deployment would require separately controlled migration execution, secret management and transport security.

New schema migrations must explicitly grant necessary runtime permissions; do not grant blanket future table/DML privileges. Retain the append-only guards. Tests run app services with runtime credentials; deliberate fault injection and schema teardown use the migration owner. The existing restore drill uses the trusted local administrator and only a disposable restored database.

### Operation scopes

| Operation | Passwords exported | Purpose |
| --- | --- | --- |
| `up` | All three to Compose | Bootstrap and health check. Verify administrator TCP rejection using the container's password inside the container. |
| `status`, `stop`, CI-only `ci-down` | None | Use [control Compose configuration](../compose.control.yaml) against the same project, service and volume. Keep those names aligned with [startup](../compose.yaml). |
| `migrate` | Migration | Run packaged Flyway migrations against the local database before starting a new version. |
| `demo`, `web`, `close-expired` | Runtime | Ordinary application commands. |
| `verify`, `browser` | Runtime and migration | Trusted isolated test infrastructure creates and tears down schemas. The browser launcher omits both from Chromium and the preview server. |

The restore drill still requires trusted Docker access to the administrator socket. The control file does not interpolate passwords. Use it only for existing containers. The browser test server still uses Spring-managed Flyway for its isolated schema. Do not use these test launchers as production entry points.

## Refreshing the database image

The [Dockerfile](../local/postgres/image/Dockerfile) uses the official PostgreSQL 18.7 Trixie index and a [Debian security snapshot](https://snapshot.debian.org/) from 15 December 2026 at 21:13:52 UTC. Use the exact [archive entry](https://snapshot.debian.org/archive/debian-security/20261215T211352Z/) when refreshing the pin. An arbitrary cutoff can resolve to different metadata as the archive catches up. APT verifies signed metadata and package hashes. Only the archived source accepts expired metadata, with a required SHA-256 pin on the signed InRelease file. Fresh builds require archive access and fail on verification errors. Ordinary APT sources stay unchanged.

Stop application writes and back up valued data before replacing the secure container. Keep the same project, credentials and volume. Run the startup command above with `--build` after image updates. A restart can reuse the old image. This change keeps PostgreSQL 18.7, the data path and initialization scripts. Never delete a volume to fix a build failure.

Use the [residual risk review](POSTGRES_SUPPLY_CHAIN_REVIEW.md) for the comparison baseline and outstanding target checks.

For each refresh, verify the official index and platform manifests, review Debian updates and verify the new snapshot signature and hash. Update the pins and package list together. Build uncached for Linux AMD64 and ARM64, compare base and derived images using the same advisory data, review residual matches and repeat the volume, integration and restore checks. Keep detailed evidence restricted. Frozen inputs require explicit updates as fixes appear.

## Legacy database transition

The previous project used passwordless local authentication. The new default Compose project uses a distinct persistent volume; it does **not** migrate or destroy the original data. Before starting the secure project, stop the old application and legacy Compose database (verify the old project/container name with `docker compose ls` and `docker ps`; stop only that container). Use a fresh secure synthetic fixture database and keep the old volume stopped. The local-web default account file is now `.forecast-local/secure-accounts.properties`; new fixture passwords and authenticator secrets must not be reused from the legacy database. If old rehearsal state must be preserved in the new setup, arrange an explicit backed-up and tested migration with the owner; never re-enable trust or copy credentials, and never delete/reset old volumes as part of ordinary startup. Do not run the old database alongside the new one.

Only remove volumes associated with an expressly disposable test project. Existing releases, external invitations and real-money activities remain disabled; operating entity, counsel and written legal review are pending.

## Credential isolation acceptance criteria

12 December 2026, internal A03 work. Use a fixed operation list. Only database startup may generate a credential file or export all three passwords. Reject unknown commands, incomplete, duplicate or unsafe inputs before launching the requested tool. Clear inherited database passwords before runtime checks. Run migrations with only the owner password and launch the normal application with only the runtime password. Keep administrator credentials out of Maven, npm and application processes. Preserve the correct-password TCP denial check and socket-based recovery drill. Browser fixtures need owner and runtime access, but Chromium and the preview server need neither. Verify the process environments with synthetic values, exercise fresh migration and runtime startup, and retain the integration, recovery and browser suites.

V13 adds synthetic trader preferences and watchlist membership. The runtime may read and insert these records and update only the preference flags and saved state. Removing a watch marks it inactive. There is no grant to change ownership, delete history or access any additional financial tables.

V14 adds bounded synthetic liquidity samples. The runtime can select and insert samples and replace the observation fields when a slot rolls over. It cannot update slot identities, market IDs or outcomes, or delete samples. These rows are derived telemetry. The trading ledger remains authoritative.

## Disposable database tests

Require a fresh random Compose project and loopback port per local verification. Accept a run only when all requested steps pass and its container, data volume, network and credentials are gone. Cleanup must reject unmarked, active, linked or foreign targets and never follow caller-supplied project names or credential paths into development data. Exercise failure, expiry, teardown errors and development protection in the launcher tests.

Use `python3 local/test_db.py run` for Maven verification or [full CI reproduction](CI.md#local-reproduction). Keep the checkout until cleanup completes. On failure, inspect the stopped container with `docker logs PROJECT-db-1` privately. The port and credentials stay under `.forecast-local/tests/PROJECT/`. Use `python3 local/test_db.py clean PROJECT` with the exact printed identifier after debugging. `python3 local/test_db.py prune` collects failed runs at least 24 hours old in this checkout, as does the next run. No background timer runs. Use the original Docker daemon. Investigate unexpected resources or missing ownership records manually. Development uses `./local/with-db.sh stop` and keeps its data.
