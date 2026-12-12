-- The queue indexes pending work. Case and reply history remains append-only.
create table pilot_support_open_case (
    case_id bigint primary key references pilot_support_case(id)
);

insert into pilot_support_open_case(case_id)
select c.id from pilot_support_case c
where not exists (select 1 from pilot_support_reply r where r.case_id = c.id);

create index pilot_support_case_trader_id_idx on pilot_support_case(trader_id, id desc);
create index pilot_support_case_routine_time_idx on pilot_support_case(trader_id, opened_at)
where topic <> 'ACCOUNT';

grant select, insert, delete on pilot_support_open_case to forecast_app;
