alter table risk_history_collection
    add column snoozed_until timestamptz,
    add column digest text not null default 'OFF' check (digest in ('OFF','DAILY','WEEKLY'));
grant update (snoozed_until,digest) on risk_history_collection to forecast_app;

alter table risk_bulk_activity add column notification_mode text
    check (notification_mode is null or (additions is not null and notification_mode in ('ADDITIONS','REMOVALS','BOTH')));

-- A change of preferences advances the cursor. Only later entries have a known mode.
update risk_bulk_activity e set notification_mode=c.alert_mode
from risk_history_collection c
where e.trader_id=c.trader_id and e.collection_id=c.id and e.entry>c.acknowledged
  and e.additions is not null and c.alert_mode<>'OFF';

create index risk_alert_history on risk_bulk_activity(trader_id,entry desc) where notification_mode is not null;

create view risk_collection_alert with (security_invoker=true) as
select trader_id,collection_id,entry,recorded_at,undone,
       case when notification_mode='REMOVALS' then 0 else additions end as added,
       case when notification_mode='ADDITIONS' then 0 else jsonb_array_length(versions)-additions end as removed
from risk_bulk_activity
where notification_mode is not null
  and (notification_mode='BOTH' or (notification_mode='ADDITIONS' and additions>0)
       or (notification_mode='REMOVALS' and jsonb_array_length(versions)>additions));
grant select on risk_collection_alert to forecast_app;
