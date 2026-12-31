create table exposure_limits (
    trader_id text primary key references trader,
    market_percent integer not null default 0 check (market_percent between 0 and 100),
    category_percent integer not null default 0 check (category_percent between 0 and 100),
    total_shares integer not null default 0 check (total_shares between 0 and 1000000000)
);

create table portfolio_scenario (
    id uuid primary key,
    trader_id text not null references trader,
    name text not null check (char_length(name) between 1 and 48),
    unique (trader_id, name)
);

create table scenario_choice (
    scenario_id uuid not null references portfolio_scenario on delete cascade,
    market_id text not null references market,
    outcome text not null check (outcome in ('YES','NO','VOID')),
    primary key (scenario_id, market_id)
);

grant select, insert on exposure_limits, scenario_choice to forecast_app;
grant update (market_percent, category_percent, total_shares) on exposure_limits to forecast_app;
grant select, insert, delete on portfolio_scenario to forecast_app;
