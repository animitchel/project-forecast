create table risk_version_annotation (
    trader_id text not null,
    version bigint not null,
    revision bigint not null check (revision > 0),
    bookmarked boolean not null,
    note text not null check (length(note) <= 1000),
    tags text not null check (length(tags) <= 263 and cardinality(string_to_array(tags, ',')) <= 8),
    primary key (trader_id, version),
    foreign key (trader_id, version) references risk_settings_change(trader_id, version)
);

grant select, insert, update (revision, bookmarked, note, tags) on risk_version_annotation to forecast_app;
