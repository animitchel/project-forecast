create table notification_settings (
    trader_id text primary key references trader,
    movement integer not null check (movement in (0,1,3,5,10)),
    reminder integer not null check (reminder in (0,15,60,1440)),
    email boolean not null,
    push_endpoint text unique check (length(push_endpoint) between 1 and 2048)
);

alter table watched_market
    add column sampled_at timestamptz,
    add column previous_yes integer,
    add column previous_no integer,
    add column previous_volume bigint,
    add column previous_open boolean,
    add column reminded_for timestamptz;

create table market_notification (
    id bigint generated always as identity primary key,
    trader_id text not null,
    market_id text not null,
    occurred_at timestamptz not null default clock_timestamp(),
    kinds text not null,
    message text not null,
    seen boolean not null default false,
    email_left smallint not null check (email_left between 0 and 3),
    push_left smallint not null check (push_left between 0 and 3),
    retry_at timestamptz not null default clock_timestamp(),
    foreign key (trader_id,market_id) references watched_market
);
create index notification_owner on market_notification(trader_id,id desc);
create index notification_due on market_notification(retry_at) where email_left > 0 or push_left > 0;

grant select, insert on notification_settings to forecast_app;
grant update (movement,reminder,email,push_endpoint) on notification_settings to forecast_app;
grant update (sampled_at,previous_yes,previous_no,previous_volume,previous_open,reminded_for)
    on watched_market to forecast_app;
grant select, insert, delete on market_notification to forecast_app;
grant update (seen,email_left,push_left,retry_at) on market_notification to forecast_app;
