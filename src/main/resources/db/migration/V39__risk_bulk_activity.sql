create table risk_bulk_activity (
    trader_id text not null references trader,
    entry bigint not null check (entry > 0),
    recorded_at timestamptz not null,
    batch_id uuid not null,
    operation text not null check (operation in ('ADD_TAGS','REMOVE_TAGS','ADD_MEMBERS','REMOVE_MEMBERS')),
    undone boolean not null,
    collection_id uuid,
    versions jsonb not null check (jsonb_typeof(versions) = 'array' and jsonb_array_length(versions) between 1 and 50),
    primary key (trader_id, entry),
    unique (trader_id, batch_id, undone),
    check ((collection_id is null) = (operation in ('ADD_TAGS','REMOVE_TAGS')))
);

grant select, insert on risk_bulk_activity to forecast_app;
