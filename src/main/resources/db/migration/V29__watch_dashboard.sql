alter table watched_market add column recorded_at timestamptz;
grant update (recorded_at) on watched_market to forecast_app;

create table watch_observation (
    id bigint generated always as identity primary key,
    trader_id text not null,
    market_id text not null,
    observed_at timestamptz not null,
    yes_ask integer check (yes_ask between 1 and 99),
    no_ask integer check (no_ask between 1 and 99),
    volume bigint not null check (volume >= 0),
    series_start boolean not null,
    foreign key (trader_id, market_id) references watched_market
);
create index watch_observation_latest on watch_observation(trader_id, market_id, id desc);
grant select, insert, delete on watch_observation to forecast_app;

create table watch_dashboard (
    trader_id text primary key references trader,
    panels text not null check (panels ~ '^(movers|cutoffs|history)(,(movers|cutoffs|history)){0,2}$')
);
grant select, insert on watch_dashboard to forecast_app;
grant update (panels) on watch_dashboard to forecast_app;
