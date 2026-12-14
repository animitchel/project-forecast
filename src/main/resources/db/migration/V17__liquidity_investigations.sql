-- One investigation per alert, including alerts cleared before an operator arrived.
create table liquidity_review (
    alert_id bigint not null references liquidity_alert,
    revision integer not null check (revision > 0),
    action text not null check (action in ('ACKNOWLEDGE','FINDING','COMPLETE','CORRECTION')),
    operator_name text not null references web_account(username),
    recorded_at timestamptz not null,
    classification text check (classification in ('CONFIRMED','FALSE_POSITIVE','EXPECTED','INSUFFICIENT','DUPLICATE')),
    source text check (source in ('OPENING','EXECUTIONS','SAMPLES','GAP')),
    rationale text check (length(trim(rationale)) between 1 and 500),
    related_id bigint references liquidity_alert,
    primary key (alert_id, revision),
    check ((action in ('FINDING','CORRECTION')) = (classification is not null)),
    check ((classification is null) = (source is null) and (classification is null) = (rationale is null)),
    check ((classification is not distinct from 'DUPLICATE') = (related_id is not null)),
    check (related_id < alert_id)
);
create unique index liquidity_review_once on liquidity_review(alert_id, action)
    where action in ('ACKNOWLEDGE','COMPLETE');
create trigger immutable_liquidity_review before update or delete or truncate on liquidity_review
    for each statement execute function prevent_history_rewrite();

-- Preserve existing decisions without fabricating an explanation.
insert into liquidity_review(alert_id, revision, action, operator_name, recorded_at)
    select id, 1, 'ACKNOWLEDGE', acknowledged_by, acknowledged_at from liquidity_alert where acknowledged_at is not null
    union all
    select id, 2, 'COMPLETE', resolved_by, resolved_at from liquidity_alert where resolved_at is not null;
revoke update(acknowledged_at, acknowledged_by, resolved_at, resolved_by) on liquidity_alert from forecast_app;
grant select, insert on liquidity_review to forecast_app;

create view liquidity_investigation with (security_invoker = true) as
select a.id, a.market_id, m.question, m.category, a.outcome, a.side, a.kind, a.opened_at,
       a.cleared_at, a.reason, a.evidence,
       case when a.kind in ('SHORTAGE','SLIPPAGE') then 'High'
            when a.kind = 'WITHDRAWAL' then 'Medium' else 'Low' end as priority,
       ack.recorded_at as acknowledged_at, done.recorded_at as resolved_at,
       case when done.alert_id is not null then 'COMPLETED'
            when ack.alert_id is not null then 'INVESTIGATING' else 'NEW' end as status,
       finding.classification, coalesce(last_action.revision, 0) as revision
from liquidity_alert a join market m on m.id = a.market_id
left join liquidity_review ack on ack.alert_id = a.id and ack.action = 'ACKNOWLEDGE'
left join liquidity_review done on done.alert_id = a.id and done.action = 'COMPLETE'
left join lateral (select classification from liquidity_review where alert_id = a.id
                   and classification is not null order by revision desc limit 1) finding on true
left join lateral (select revision from liquidity_review where alert_id = a.id
                   order by revision desc limit 1) last_action on true
where m.publication_state = 'OPEN' and not m.pilot_only;
grant select on liquidity_investigation to forecast_app;
