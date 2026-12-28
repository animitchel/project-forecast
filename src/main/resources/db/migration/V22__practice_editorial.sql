create table news_candidate (
    id uuid primary key default gen_random_uuid(),
    event_id text not null references discovery_event,
    publisher text not null,
    url text not null unique,
    source_date date not null,
    headline text not null,
    summary text not null,
    received_at timestamptz not null default statement_timestamp()
);
create table news_decision (
    report_id uuid not null references news_candidate,
    step integer not null,
    action text not null,
    reviewer text not null references web_account(username),
    decided_at timestamptz not null default statement_timestamp(),
    publish_at timestamptz,
    insight text,
    primary key(report_id,step),
    check ((step=1 and action in ('APPROVE','DECLINE')) or (step=2 and action='WITHDRAW')),
    check ((action='APPROVE' and publish_at is not null and publish_at>=decided_at
              and insight is not null and length(trim(insight)) between 1 and 600)
        or (action<>'APPROVE' and publish_at is null and insight is null))
);
create view news_status with (security_invoker=true) as
select n.*, d.publish_at, d.insight, coalesce(w.reviewer,d.reviewer) as reviewer,
    case when w.report_id is not null then 'WITHDRAWN'
         when d.action='DECLINE' then 'DECLINED'
         when d.publish_at<=now() then 'LIVE'
         when d.publish_at is not null then 'SCHEDULED'
         else 'PENDING' end as state
from news_candidate n
left join news_decision d on d.report_id=n.id and d.step=1
left join news_decision w on w.report_id=n.id and w.step=2;

create table news_follow (
    trader_id text not null references trader,
    event_id text not null references discovery_event,
    since timestamptz not null default statement_timestamp(),
    primary key(trader_id,event_id)
);
create table news_seen (
    trader_id text not null references trader,
    report_id uuid not null references news_candidate,
    primary key(trader_id,report_id)
);
grant select,insert on news_candidate,news_decision,news_follow,news_seen to forecast_app;
grant delete on news_follow to forecast_app;
grant select on news_status to forecast_app;
