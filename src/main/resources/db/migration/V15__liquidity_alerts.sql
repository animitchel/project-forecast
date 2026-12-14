create table liquidity_scan (
    singleton boolean primary key check (singleton),
    checked_at timestamptz
);
insert into liquidity_scan(singleton) values(true);
grant select, update(checked_at) on liquidity_scan to forecast_app;

create table liquidity_alert (
    id bigint generated always as identity primary key,
    market_id text not null references market,
    outcome text not null check (outcome in ('YES','NO')),
    side text not null check (side in ('BUY','SELL','BOOK')),
    kind text not null check (kind in ('SHORTAGE','SLIPPAGE','WITHDRAWAL','WAITING')),
    opened_at timestamptz not null,
    acknowledged_at timestamptz,
    acknowledged_by text references web_account(username),
    resolved_at timestamptz,
    resolved_by text references web_account(username),
    cleared_at timestamptz,
    reason text check (reason in ('RECOVERED','CLOSED')),
    check ((kind = 'SHORTAGE') = (side = 'BOOK')),
    check ((acknowledged_at is null) = (acknowledged_by is null)),
    check ((resolved_at is null) = (resolved_by is null)),
    check ((cleared_at is null) = (reason is null)),
    check (acknowledged_at >= opened_at),
    check (resolved_at is null or (acknowledged_at is not null and resolved_at >= acknowledged_at)),
    check (cleared_at >= greatest(opened_at, acknowledged_at, resolved_at))
);
create unique index liquidity_episode on liquidity_alert(market_id, outcome, side, kind)
    where cleared_at is null;
grant select, insert(market_id, outcome, side, kind, opened_at),
    update(acknowledged_at, acknowledged_by, resolved_at, resolved_by, cleared_at, reason)
    on liquidity_alert to forecast_app;
