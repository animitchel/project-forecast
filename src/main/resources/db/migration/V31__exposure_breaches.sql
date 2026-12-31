create table exposure_breach (
    id uuid primary key,
    trader_id text not null references trader,
    scope text not null check (scope in ('TOTAL','CATEGORY','MARKET')),
    subject text not null,
    label text not null,
    threshold integer not null check (threshold > 0),
    amount numeric not null check (amount > 0),
    total numeric not null check (total >= amount),
    detected_at timestamptz not null,
    acknowledged_at timestamptz,
    ended_at timestamptz,
    reason text check (reason in ('RECOVERED','CHANGED','DISABLED')),
    end_amount numeric,
    end_total numeric,
    recovery_ack_at timestamptz,
    check ((ended_at is null) = (reason is null)),
    check ((ended_at is null) = (end_amount is null)),
    check ((ended_at is null) = (end_total is null)),
    check (recovery_ack_at is null or reason is not distinct from 'RECOVERED')
);

create unique index one_active_exposure_breach on exposure_breach(trader_id, scope, subject)
    where ended_at is null;
create index exposure_breach_history on exposure_breach(trader_id, ended_at desc, id);
grant select, insert on exposure_breach to forecast_app;
grant update (acknowledged_at, ended_at, reason, end_amount, end_total, recovery_ack_at)
    on exposure_breach to forecast_app;
