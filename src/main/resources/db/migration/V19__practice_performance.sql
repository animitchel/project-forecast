-- Editorial results only. The runtime cannot publish or change outcomes.
create table discovery_result (
    event_id text primary key references discovery_event,
    outcome boolean not null,
    source_url text not null check (source_url like 'https://%'),
    reviewed_at timestamptz not null
);
grant select on discovery_result to forecast_app;

create table discovery_ranking (
    trader_id text primary key references trader,
    listed boolean not null
);
grant select, insert on discovery_ranking to forecast_app;
grant update (listed) on discovery_ranking to forecast_app;
