# Repository guidance

## Scope and authority
Use Project Forecast as the internal MVP name. Choose the public brand jointly with the team when ready. Inspect the project before implementation and verify which design proposals have been implemented. Read README.md and docs/DECISIONS.md first, then the documents relevant to the change.

## Product boundaries
Build a centralized, peer-to-peer binary prediction exchange. Nigeria first, Ghana second; naira first. Support politics, sports, entertainment and economic events in the data model. Software support never implies permission to offer a category. Start with non-purchasable, non-transferable, non-redeemable virtual credits. Real-money deposits, withdrawals, trading and prizes must remain disabled until all required licences and approvals are obtained, documented and independently signed off for the exact operator, jurisdiction, category and payment flow. Virtual-money public release also requires legal review.

## Working method
Use small reviewable changes. Document requirements and acceptance criteria before coding. Inspect dependencies, build commands, repository instructions and existing patterns; do not invent completed integrations or test results. Update the relevant design documents and decision records when behavior changes. Distinguish confirmed scope, observed repository facts, proposed design, hypotheses and externally verified facts. Cite dated primary sources for external factual claims; historical chat text alone is not verification.

## Engineering direction
Proposed stack: Java/Spring Boot, PostgreSQL, Redis, React/TypeScript and Docker. Confirm supported versions at implementation time. Prefer a modular monolith initially. PostgreSQL owns durable trading and ledger state; Redis must not be the balance or matching authority. Keep identity, eligibility, markets, orders, matching, ledger, resolution, payments and audit boundaries explicit.

Use integer minor currency units and integer share quantities; never floating point for balances, fees or settlement. Enforce atomic reserve/match/post operations, idempotency, deterministic ordering, complete collateralization and immutable double-entry journals. Do not enable leverage, naked shorting, crypto or cross-currency matching in the MVP.

## Security and verification
Never commit credentials or sensitive personal data. Use least privilege, redact logs, require strong staff authentication and dual approval for privileged money and resolution actions. Do not bypass eligibility gates or weaken controls to make a test pass. Test money conservation, concurrent matching, duplicate requests/events, failure recovery and settlement replay. Run repository-required checks appropriate to the change and report what actually ran. Documentation-only changes require link and consistency checks, not artificial code tests.

## Operations
Use simulations and local environments by default. Do not deploy, move real funds or activate production payment credentials as part of ordinary implementation. A real-money release requires the evidence and sign-offs in docs/REGULATORY_COMPLIANCE.md. User authorization cannot substitute for licensing. Record unresolved questions rather than silently deciding legal or custody matters.

## Disposable database tests
Use `python3 local/test_db.py run` for local database verification and add `--full` for [CI reproduction](docs/CI.md#local-reproduction). Successful runs must remove their database, container, volume, network and private credentials. Stop failures for debugging and collect them on the next run after 24 hours or explicitly after debugging. Preserve the main development database, its credentials and all unmarked projects. Never use global pruning or volume teardown on a development project. Report cleanup errors and the retained project without printing secrets.
