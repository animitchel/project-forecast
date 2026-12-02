# Project Forecast

Project Forecast is the internal MVP name. The team will choose the public brand together.

**Status as of 2 December 2026.** The local virtual-credit trading prototype is implemented. Public pilot, licences, provider contracts and production deployment are pending.

The agreed direction is a centralized naira-first peer-to-peer prediction market: Nigeria first, Ghana second, with politics, sports, entertainment and economic events supported by one binary trading model. Initial development uses virtual credits only. Real-money operation requires all applicable licences and approvals before activation.

## Run the local prototype

Install Java 25, Maven 3.6.3 or newer and Docker Compose. From the repository root:

```sh
docker compose up -d --wait db
mvn verify
java -jar target/project-forecast-0.1.0-SNAPSHOT.jar --forecast.demo=true
```

The demo runs in the terminal using fictional fixtures. On a fresh database, it prints 960 available credits for Alice, 940 for Bob, zero reserves and 100 credits held as collateral. Re-running the demo reuses the same request keys. The jar also accepts `--forecast.close-expired=true` to close markets past their UTC cutoff.

The database listens on host loopback only, with disposable local authentication and a persistent Compose volume. The app connects as the local database owner, a non-superuser. Set `FORECAST_DB_PORT` for Compose and Java if port 55432 is taken. Tests create and clean up isolated schemas in the local database. Use `docker compose stop db` to stop it and preserve data.

## Run the local browser exchange

Use Java 25, Node.js 24, Maven and Docker Compose. From the repository root:

```sh
docker compose up -d --wait db
mvn verify
java -jar target/project-forecast-0.1.0-SNAPSHOT.jar --spring.profiles.active=local-web
```

In a second terminal:

```sh
cd web
npm ci
npm run dev
```

Open [the local exchange](http://127.0.0.1:5173/). Local setup generates separate passwords for `alice` and `bob` in the private, ignored `.forecast-local/accounts.properties` file. Use separate browser profiles for the two traders. The server and browser tooling bind to loopback. Use `FORECAST_API_PORT` in both terminals if port 8080 is occupied. A fresh database or schema gives both traders 1,000 virtual credits.

With the database running and the jar built, run the browser checks from `web`:

```sh
npx playwright install chromium --only-shell
npm run build
npm test
```

The browser suite starts its own servers on ports 8087 and 5187 and creates an isolated PostgreSQL schema. See the [Stage 2 acceptance criteria](docs/STAGE_2_VIRTUAL_EXPERIENCE.md).

## Reading order
- [Product requirements](docs/PRODUCT_REQUIREMENTS.md)
- [Business model](docs/BUSINESS_MODEL.md) and [market research](docs/MARKET_RESEARCH.md)
- [Compliance and release gates](docs/REGULATORY_COMPLIANCE.md)
- [Local prototype requirements and decisions](docs/LOCAL_PROTOTYPE.md) and [Nigeria pilot counsel brief](docs/NIGERIA_PILOT_REVIEW.md)
- [Architecture](docs/SYSTEM_ARCHITECTURE.md), [trading](docs/TRADING_ENGINE.md), [settlement](docs/MARKET_RESOLUTION.md)
- [Security](docs/SECURITY_REQUIREMENTS.md), [roadmap](docs/MVP_ROADMAP.md), [decisions](docs/DECISIONS.md)

## Evidence labels
**Confirmed scope** means requested in this task or supported by the retrieved planning conversation, not externally validated. **Observed** means inspected locally. **Proposed** is an engineering or business recommendation awaiting review. **Hypothesis** requires research. **Verified external fact** requires a primary source, access date, jurisdiction and applicability notes. No current legal or market-size claims are presented as verified external facts in this pack.

See the roadmap for the next milestone and the decisions log for open appointments and launch questions.
