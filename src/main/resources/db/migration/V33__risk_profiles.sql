create table risk_profile (
    id uuid primary key,
    trader_id text not null references trader,
    name text not null check (char_length(name) between 1 and 48),
    market_percent integer not null check (market_percent between 0 and 100),
    category_percent integer not null check (category_percent between 0 and 100),
    total_shares integer not null check (total_shares between 0 and 1000000000)
);
create unique index risk_profile_names on risk_profile(trader_id, lower(name));

create table risk_profile_rule (
    profile_id uuid not null references risk_profile on delete cascade,
    scope text not null,
    subject text not null,
    percent_limit integer,
    notify_breach boolean not null,
    notify_recovery boolean not null,
    primary key (profile_id, scope, subject)
);

grant select, insert, delete on risk_profile to forecast_app;
grant select, insert on risk_profile_rule to forecast_app;
