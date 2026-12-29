alter table watched_market add column snoozed_until timestamptz;
alter table market_notification
    add column priority smallint not null default 0 check (priority between 0 and 3),
    add column email_attempts smallint not null default 0 check (email_attempts between 0 and 3),
    add column push_attempts smallint not null default 0 check (push_attempts between 0 and 3),
    add column email_state text not null default 'Off',
    add column push_state text not null default 'Off',
    add column email_changed timestamptz,
    add column push_changed timestamptz;

update market_notification set
    priority=case when kinds like '%Closing%' then 3 when kinds like '%Prices%Trades%' then 1 else 0 end,
    email_attempts=case when email_left>0 then 3-email_left else 0 end,
    push_attempts=case when push_left>0 then 3-push_left else 0 end,
    email_state=case when email_batch is not null then 'Accepted' when email_left>0 then 'Queued' else 'Unknown' end,
    push_state=case when push_batch is not null then 'Accepted' when push_left>0 then 'Queued' else 'Unknown' end;

grant update (snoozed_until) on watched_market to forecast_app;
grant update (email_attempts,push_attempts,email_state,push_state,email_changed,push_changed)
    on market_notification to forecast_app;
