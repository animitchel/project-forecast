alter table news_candidate alter column event_id drop not null;
alter table news_candidate add column origin text not null default 'Inbox' check (origin in ('Inbox','NewsAPI'));
alter table news_candidate add column match_reason text not null default 'Provided';
alter table news_candidate add column source_time timestamptz;
alter table news_decision add column assigned_event text references discovery_event;
alter table news_decision add column urgent boolean not null default false;
alter table news_decision add check (action='APPROVE' or (assigned_event is null and not urgent));

-- Keep the original suggestion for review. Readers see only the final assignment after approval.
create or replace view news_status with (security_invoker=true) as
select n.id,coalesce(d.assigned_event,n.event_id) as event_id,n.publisher,n.url,n.source_date,
       n.headline,n.summary,n.received_at,d.publish_at,d.insight,coalesce(w.reviewer,d.reviewer) as reviewer,
       case when w.report_id is not null then 'WITHDRAWN'
            when d.action='DECLINE' then 'DECLINED'
            when d.publish_at<=now() then 'LIVE'
            when d.publish_at is not null then 'SCHEDULED'
            else 'PENDING' end as state,
       n.origin,n.match_reason,n.event_id as suggested_event,d.decided_at,
       coalesce(n.source_time,n.source_date::timestamp at time zone 'UTC') as source_time,
       coalesce(d.urgent and w.report_id is null and d.publish_at<=now()
           and now()<d.publish_at+interval '1 hour'
           and now()<coalesce(n.source_time,n.source_date::timestamp at time zone 'UTC')+interval '24 hours',false) as breaking
from news_candidate n
left join news_decision d on d.report_id=n.id and d.step=1
left join news_decision w on w.report_id=n.id and w.step=2;
