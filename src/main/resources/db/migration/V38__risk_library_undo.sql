create table risk_history_undo (
    trader_id text primary key references trader,
    id uuid not null unique,
    collection_id uuid,
    -- Keep a new generation after undo so earlier confirmations stay stale.
    changes jsonb,
    check (changes is not null or collection_id is null),
    foreign key (trader_id,collection_id) references risk_history_collection on delete cascade
);

grant select, insert, delete, update (id, collection_id, changes) on risk_history_undo to forecast_app;
