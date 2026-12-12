create table trader_preferences (
    trader_id text primary key references trader,
    show_balances boolean not null,
    show_guide boolean not null,
    trade_updates boolean not null,
    resolution_updates boolean not null
);

create table watched_market (
    trader_id text not null references trader,
    market_id text not null references market,
    saved boolean not null,
    primary key (trader_id, market_id)
);

grant select, insert on trader_preferences, watched_market to forecast_app;
grant update (show_balances, show_guide, trade_updates, resolution_updates) on trader_preferences to forecast_app;
grant update (saved) on watched_market to forecast_app;
