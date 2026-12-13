-- Bounded synthetic telemetry. Slot numbers repeat daily, independently for each outcome.
create table liquidity_sample (
    market_id text not null references market,
    outcome text not null check (outcome in ('YES', 'NO')),
    slot integer not null check (slot between 0 and 287),
    observed_at timestamptz not null,
    closed boolean not null,
    matched_shares bigint not null check (matched_shares >= 0),
    filled_orders bigint not null check (filled_orders >= 0),
    cancelled bigint not null check (cancelled >= 0),
    bid integer check (bid between 1 and 99),
    ask integer check (ask between 1 and 99),
    bid_shares bigint not null check (bid_shares >= 0),
    ask_shares bigint not null check (ask_shares >= 0),
    primary key (market_id, outcome, slot),
    check (slot = mod(floor(extract(epoch from observed_at) / 300), 288)),
    check ((bid is null) = (bid_shares = 0) and (ask is null) = (ask_shares = 0)),
    check (not closed or (bid is null and ask is null))
);

grant select, insert on liquidity_sample to forecast_app;
grant update (observed_at, closed, matched_shares, filled_orders, cancelled, bid, ask, bid_shares, ask_shares)
    on liquidity_sample to forecast_app;
