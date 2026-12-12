# Security requirements

Status: proposed baseline; no completed source security audit. See the [A01 control mapping](A01_CONTROL_EVIDENCE.md) and [internal assurance register](INTERNAL_ASSURANCE.md). Registered assessment and independent sign-off remain pending.

Successful local form login must initialise the replacement session CSRF token before acknowledging success. Never return the token in the login response. Keep the existing CSRF endpoint and reject missing, invalid and pre-login tokens on authenticated writes. See [concurrent request acceptance checks](STAGE_4_PILOT_READINESS.md#concurrent-requests-after-login).

The [Stage 2 simulation](STAGE_2_VIRTUAL_EXPERIENCE.md) uses generated test identities, server-side sessions, CSRF protection, local rate limits, separate staff permissions and replay-protected staff TOTP. See [local authentication admission limits](LOCAL_AUTH_LIMITS.md) for the bounded per-account and credential-operation controls. These controls support local testing with fictional data. A public pilot requires its own review.

## Assets and threats
Protect identity data, credentials, balances, collateral, order priority, resolution integrity and audit evidence. Model account takeover, insider misuse, duplicate payment callbacks, overspending races, market manipulation, source tampering, denial of service and dependency compromise. Centralized operation makes privileged access and custody critical trust boundaries.

## Required controls
Use established authentication libraries, strong password hashing if passwords are supported, secure sessions, CSRF protection where applicable, output encoding and server-side validation. Require MFA for staff and step-up checks for future withdrawals or sensitive account changes. Rate-limit auth, order and recovery endpoints; prevent enumeration and audit recovery changes.

Enforce object-level authorization and least-privilege staff roles. Separate rule creation, approval, resolution, finance and security operations; require dual control for sensitive actions. Staff accounts must not evade self-trade, conflict or eligibility restrictions. Detect wash trades and unusual orders; retain investigation evidence with access controls.

Keep secrets in managed configuration, encrypt transport and sensitive stored data, minimize collected identity documents and never place them in public Git or ordinary logs. Define retention/deletion with counsel, preserving required ledger/audit records under access restrictions. Validate webhooks using provider-supported signatures, replay defenses and durable deduplication when providers are selected.

Protect append-only journals and tamper-evident audit exports with restricted write paths. Alert on imbalance, collateral shortfall, privileged changes, failed reconciliation and licence-gate failure. Reconcile custody/provider balances independently of application balances before a real-money launch.

## Release evidence
Threat model; authorization and concurrency tests; dependency/secret scanning; sensitive-data review; independent assessment before real money; no unresolved critical/high exploitable issues; restore/recovery exercise; incident runbooks and named responders. Severity exceptions require documented risk ownership and cannot waive legal or money-conservation requirements.

Incident procedure: contain affected actions, preserve evidence, reconcile state, investigate, and restore under dual control. Legal/compliance determines notification duties and timing from current applicable rules. Do not automatically delete evidence or deny legitimate access to funds as a generic incident response.
