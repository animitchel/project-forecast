create table discovery_card (
    trader_id text primary key references trader,
    symbol text not null check (symbol in ('Star','Cup','Target','Flame')),
    topic text not null check (topic in ('Sports','Economics','Entertainment','Politics')),
    listed boolean not null
);
grant select, insert on discovery_card to forecast_app;
grant update (symbol,topic,listed) on discovery_card to forecast_app;

create table discovery_comment (
    id uuid primary key default gen_random_uuid(),
    event_id text not null references discovery_event,
    author text not null references trader,
    body text not null check (length(body) between 1 and 400),
    submitted_at timestamptz not null default statement_timestamp(),
    unique (event_id,author,body)
);
create table discovery_moderation (
    comment_id uuid not null references discovery_comment,
    step integer not null,
    action text not null,
    reviewer text not null references web_account(username),
    decided_at timestamptz not null default statement_timestamp(),
    primary key (comment_id,step),
    check ((step=1 and action in ('APPROVED','DECLINED')) or (step=2 and action='REMOVED'))
);
create view discovery_thread with (security_invoker=true) as
select c.*, coalesce(r.action,d.action,'PENDING') as state
from discovery_comment c
left join discovery_moderation d on d.comment_id=c.id and d.step=1
left join discovery_moderation r on r.comment_id=c.id and r.step=2;
grant select, insert on discovery_comment, discovery_moderation to forecast_app;
grant select on discovery_thread to forecast_app;
