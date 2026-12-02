alter table web_account
    drop constraint web_account_role_check,
    alter column trader_id drop not null,
    add column totp_secret bytea,
    add column last_totp_step bigint,
    add check (
        (role = 'TRADER' and trader_id is not null and totp_secret is null and last_totp_step is null)
        or (role in ('MARKET_AUTHOR', 'MARKET_REVIEWER') and trader_id is null
            and totp_secret is not null and octet_length(totp_secret) = 20)
    );

alter table market
    add column publication_state text not null default 'OPEN' check (publication_state in ('DRAFT', 'REVIEWED', 'OPEN')),
    add check (publication_state = 'OPEN' or not closed);
alter table market alter column publication_state drop default;

create table staff_market_audit (
    market_id text not null references market,
    state text not null check (state in ('DRAFT', 'REVIEWED', 'OPEN')),
    actor text not null references web_account(username),
    occurred_at timestamptz not null,
    primary key (market_id, state)
);

create trigger immutable_staff_market_audit before update or delete or truncate on staff_market_audit
for each statement execute function prevent_history_rewrite();

create function enforce_market_publication() returns trigger language plpgsql as $$
begin
    if old.publication_state <> new.publication_state
        and not ((old.publication_state = 'DRAFT' and new.publication_state = 'REVIEWED')
              or (old.publication_state = 'REVIEWED' and new.publication_state = 'OPEN')) then
        raise exception 'Invalid market publication transition';
    end if;
    if (old.publication_state <> 'DRAFT' or new.publication_state <> 'DRAFT')
        and (new.category, new.question, new.closes_at) is distinct from
            (old.category, old.question, old.closes_at) then
        raise exception 'Reviewed market terms are immutable';
    end if;
    if old.closed and not new.closed then
        raise exception 'Closed markets cannot reopen';
    end if;
    return new;
end;
$$;

create trigger guard_market_publication before update on market
for each row execute function enforce_market_publication();
