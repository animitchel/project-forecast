alter table watched_market
    add column target_outcome text check (target_outcome in ('YES','NO')),
    add column target_direction text check (target_direction in ('Rise','Fall')),
    add column target_price integer check (target_price between 1 and 99),
    add column target_ready boolean not null default false,
    add constraint valid_watch_target check (
        (target_price is null and target_outcome is null and target_direction is null and not target_ready)
        or (saved and target_price is not null and target_outcome is not null and target_direction is not null));

grant update (target_outcome,target_direction,target_price,target_ready) on watched_market to forecast_app;
