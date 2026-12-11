# Local database authentication and permissions

Accepted internal scope, 11 December 2026. Owner: Mitchel Ani. Only the disposable fictional-data environment is in scope.

## Requirements and acceptance

- Require authenticated TCP access using SCRAM for both application and migration roles; preserve host loopback binding and reject TCP administrator access.
- Generate independent random credentials in a private ignored file without printing or committing them. Fail closed on missing credentials; reuse the same file for startup, tests, restart and teardown.
- Run Flyway as the non-superuser schema owner, and normal JDBC queries as a non-owning runtime role. Grant only the required reads, inserts, sequence usage and mutable columns; deny schema/object creation, role escalation, deletion, truncation and alteration of historical records or triggers. PostgreSQL row locks require UPDATE on at least one column; the append-only support case trigger remains effective for lock-only privileges.
- Preserve transaction locking, one-time credits, synthetic audience restrictions, recovery, independent review, reconciliation and settlement. Do not change real-user eligibility, release gates or payments.
- Validate failed missing/incorrect-password connections, valid role access, denied runtime DDL and history mutations, and ordinary virtual trading. Run the full isolated integration, restore and browser suites.

## Run and maintain safely

From the repository root, with OpenSSL, Docker Compose and Java 25:

```sh
./local/with-db.sh docker compose up -d --wait db
./local/with-db.sh mvn verify
./local/with-db.sh java -jar target/project-forecast-0.1.0-SNAPSHOT.jar --spring.profiles.active=local-web
```

The wrapper uses `.forecast-local/database.env` (0600); do not display, change, delete, commit or share that file. The local workstation user and Docker administrator are trusted; they can access local credentials and data. For a concurrent disposable project, set COMPOSE_PROJECT_NAME, FORECAST_DB_PORT and FORECAST_DB_ENV_FILE to unique values (use an absolute path for the credentials file) before startup and reuse them until teardown. The wrapper rejects missing/invalid credential fields and unsafe file mode. It does not execute the credential file as shell code. Do not print resolved Compose config or container environment. A lost credential file requires deliberate administrator recovery or a new disposable database, not silent rotation.

- `forecast_admin`: container-local administrator via Unix socket only; used for initialization and isolated restore drill.
- `forecast`: authenticated migration owner; creates schemas and Flyway-managed objects. Only migration and deliberately privileged test setup/cleanup should use it.
- `forecast_app`: authenticated JDBC runtime, with explicit grants in V11 and no migration/schema ownership. The app still holds its migration credential during startup, so this is SQL-role separation, not containment of a compromised application process or workstation owner. Public deployment would require separately controlled migration execution, secret management and transport security.

New schema migrations must explicitly grant necessary runtime permissions; do not grant blanket future table/DML privileges. Retain the append-only guards. Tests run app services with runtime credentials; deliberate fault injection and schema teardown use the migration owner. The existing restore drill uses the trusted local administrator and only a disposable restored database.

## Legacy database transition

The previous project used passwordless local authentication. The new default Compose project uses a distinct persistent volume; it does **not** migrate or destroy the original data. Before starting the secure project, stop the old application and legacy Compose database (verify the old project/container name with `docker compose ls` and `docker ps`; stop only that container). Use a fresh secure synthetic fixture database and keep the old volume stopped. The local-web default account file is now `.forecast-local/secure-accounts.properties`; new fixture passwords and authenticator secrets must not be reused from the legacy database. If old rehearsal state must be preserved in the new setup, arrange an explicit backed-up and tested migration with the owner; never re-enable trust or copy credentials, and never delete/reset old volumes as part of ordinary startup. Do not run the old database alongside the new one.

Only remove volumes associated with an expressly disposable test project. Existing releases, external invitations and real-money activities remain disabled; operating entity, counsel and written legal review are pending.
