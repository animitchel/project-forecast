alter table notification_settings
    add column smart boolean not null default false,
    add column quiet_start text not null default '',
    add column quiet_end text not null default '',
    add column digest_at text not null default '',
    add constraint valid_quiet_hours check (
        (quiet_start='' and quiet_end='') or
        (quiet_start ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' and
         quiet_end ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' and quiet_start<>quiet_end)),
    add constraint valid_digest_time check (digest_at='' or digest_at ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$');

alter table market_notification
    add column push_retry_at timestamptz not null default clock_timestamp(),
    add column email_batch uuid,
    add column push_batch uuid;

update market_notification set push_retry_at=retry_at where push_left>0;
grant update (smart,quiet_start,quiet_end,digest_at) on notification_settings to forecast_app;
grant update (push_retry_at,email_batch,push_batch) on market_notification to forecast_app;
