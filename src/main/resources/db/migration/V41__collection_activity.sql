alter table risk_history_collection add column tracked_from timestamptz not null default now();
alter table risk_bulk_activity add column additions integer
    check (additions is null or (collection_id is not null and additions between 0 and jsonb_array_length(versions)));
create index risk_collection_activity_window on risk_bulk_activity(trader_id,collection_id,recorded_at)
    where additions is not null;
