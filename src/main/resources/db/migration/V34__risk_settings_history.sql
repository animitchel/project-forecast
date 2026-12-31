create table risk_settings_change (
    id uuid not null unique,
    trader_id text not null references trader,
    version bigint not null check (version > 0),
    recorded_at timestamptz not null,
    action text not null check (action in ('DEFAULTS','RULE','REMOVE_RULE','BATCH','CREATE','UPDATE','DELETE','ROLLBACK')),
    profile_id uuid,
    profile_name text,
    previous_settings jsonb,
    resulting_settings jsonb,
    source_version bigint,
    source_side text check (source_side in ('before','after')),
    primary key (trader_id, version),
    foreign key (trader_id, source_version) references risk_settings_change(trader_id, version),
    check ((profile_id is null) = (profile_name is null)),
    check (previous_settings is distinct from resulting_settings),
    check ((action='ROLLBACK') = (source_version is not null)),
    check ((source_version is null) = (source_side is null)),
    check (source_version < version)
);

grant select, insert on risk_settings_change to forecast_app;
