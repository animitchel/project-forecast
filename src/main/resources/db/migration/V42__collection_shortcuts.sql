create table risk_comparison_shortcut (
    trader_id text not null,
    id uuid not null,
    a uuid not null,
    b uuid not null,
    reviewed bigint not null check (reviewed >= 0),
    primary key (trader_id,id),
    unique (trader_id,a,b),
    check (a <> b),
    foreign key (trader_id,a) references risk_history_collection on delete cascade,
    foreign key (trader_id,b) references risk_history_collection on delete cascade
);
grant select, insert, delete, update (reviewed) on risk_comparison_shortcut to forecast_app;

alter table risk_history_collection
    add column alert_mode text not null default 'OFF' check (alert_mode in ('OFF','ADDITIONS','REMOVALS','BOTH')),
    add column acknowledged bigint not null default 0 check (acknowledged >= 0);
grant update (alert_mode,acknowledged) on risk_history_collection to forecast_app;
create index risk_collection_activity_entry on risk_bulk_activity(trader_id,collection_id,entry)
    where additions is not null;
