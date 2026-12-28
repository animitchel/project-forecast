alter table watched_market
    add column list_names varchar(198) not null default '',
    add column movement integer not null default -1 check (movement between -1 and 99),
    add column outcome_filter text not null default 'Both' check (outcome_filter in ('Both','YES','NO')),
    add column direction_filter text not null default 'Either' check (direction_filter in ('Either','Rise','Fall')),
    add column reminder integer not null default -1 check (reminder in (-1,0,15,60,1440)),
    add column muted boolean not null default false;

grant update (list_names, movement, outcome_filter, direction_filter, reminder, muted)
    on watched_market to forecast_app;
