create table risk_history_collection (
    trader_id text not null references trader,
    id uuid not null,
    name text not null check (length(name) between 1 and 60),
    primary key (trader_id,id)
);
create unique index risk_collection_name on risk_history_collection(trader_id,lower(name));

create table risk_history_member (
    trader_id text not null,
    collection_id uuid not null,
    version bigint not null,
    primary key (trader_id,collection_id,version),
    foreign key (trader_id,collection_id) references risk_history_collection on delete cascade,
    foreign key (trader_id,version) references risk_settings_change
);

create table risk_history_filter (
    trader_id text not null references trader,
    id uuid not null,
    name text not null check (length(name) between 1 and 60),
    criteria jsonb not null,
    collection_id uuid,
    primary key (trader_id,id),
    foreign key (trader_id,collection_id) references risk_history_collection
);
create unique index risk_filter_name on risk_history_filter(trader_id,lower(name));

grant select, insert, delete on risk_history_filter, risk_history_collection, risk_history_member to forecast_app;
