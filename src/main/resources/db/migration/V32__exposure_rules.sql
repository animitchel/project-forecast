create table exposure_rule (
    trader_id text not null references exposure_limits(trader_id),
    scope text not null check (scope in ('MARKET', 'CATEGORY', 'TOTAL')),
    subject text not null,
    percent_limit integer check (percent_limit between 0 and 100),
    notify_breach boolean not null,
    notify_recovery boolean not null,
    primary key (trader_id, scope, subject),
    check (scope <> 'TOTAL' or subject = ''),
    check (subject <> '' or percent_limit is null),
    check (scope <> 'CATEGORY' or subject in ('','POLITICS','SPORTS','ENTERTAINMENT','ECONOMICS'))
);

alter table exposure_breach
    add column notify_breach boolean not null default true,
    add column notify_recovery boolean not null default true;

grant select, insert, delete on exposure_rule to forecast_app;
grant update (percent_limit, notify_breach, notify_recovery) on exposure_rule to forecast_app;
grant update (notify_recovery) on exposure_breach to forecast_app;
