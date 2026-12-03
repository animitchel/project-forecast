alter table web_account drop constraint web_account_fixture_role;
alter table web_account add constraint web_account_fixture_role check (
    (role in ('TRADER', 'PILOT_TRADER') and trader_id is not null and totp_secret is null and last_totp_step is null)
    or (role in ('MARKET_AUTHOR', 'MARKET_REVIEWER', 'RESOLVER', 'RESOLUTION_REVIEWER', 'PILOT_OPERATOR')
        and trader_id is null and totp_secret is not null and octet_length(totp_secret) = 20)
);

alter table market add column pilot_only boolean not null default false;
alter table market add check (not pilot_only or category = 'ENTERTAINMENT');
-- A fixed identifier prevents a fixture market from being silently relabelled as a pilot market.
alter table market add check (pilot_only = (id = 'pilot-rehearsal-award'));

create table pilot_rehearsal (
    singleton boolean primary key default true check (singleton),
    starts_at timestamptz,
    ends_at timestamptz,
    paused boolean not null default true,
    check ((starts_at is null and ends_at is null and paused)
        or (starts_at is not null and ends_at is not null and ends_at = starts_at + interval '336 hours'))
);
insert into pilot_rehearsal default values;

create table pilot_invite (
    token_hash bytea primary key check (octet_length(token_hash) = 32),
    username text not null unique,
    issued_by text not null references web_account(username),
    issued_at timestamptz not null,
    expires_at timestamptz not null check (expires_at > issued_at),
    unique (token_hash, username)
);

create table pilot_member (
    trader_id text primary key references trader,
    invite_hash bytea not null unique references pilot_invite(token_hash),
    territory text not null check (territory = 'NG-LA'),
    synthetic_adult boolean not null check (synthetic_adult),
    terms_version text not null,
    privacy_version text not null,
    accepted_at timestamptz not null,
    session_revision bigint not null default 0 check (session_revision >= 0),
    foreign key (invite_hash, trader_id) references pilot_invite(token_hash, username)
);

create function guard_pilot_membership() returns trigger language plpgsql as $$
begin
    if (new.trader_id, new.invite_hash, new.territory, new.synthetic_adult,
        new.terms_version, new.privacy_version, new.accepted_at)
        is distinct from (old.trader_id, old.invite_hash, old.territory, old.synthetic_adult,
            old.terms_version, old.privacy_version, old.accepted_at)
        or new.session_revision <> old.session_revision + 1 then
        raise exception 'Pilot eligibility and acknowledgements are immutable';
    end if;
    return new;
end;
$$;
create trigger frozen_pilot_membership before update on pilot_member
for each row execute function guard_pilot_membership();

alter table credit_journal add column pilot_trader_id text unique references pilot_member(trader_id);
alter table credit_journal add check ((reason = 'PILOT_GRANT') = (pilot_trader_id is not null));
alter table credit_journal add check (pilot_trader_id is null or (
    settlement_item_id is null and market_id is null and debit_account = 'issuance'
    and credit_account = 'available/' || pilot_trader_id and amount = 1000));

create table pilot_support_case (
    id bigint generated always as identity primary key,
    trader_id text not null references pilot_member,
    topic text not null check (topic in ('ACCOUNT', 'TRADING', 'RESOLUTION', 'ACCESSIBILITY')),
    message text not null check (char_length(btrim(message)) between 1 and 800),
    opened_at timestamptz not null
);

create table pilot_support_reply (
    case_id bigint primary key references pilot_support_case,
    operator text not null references web_account(username),
    message text not null check (char_length(btrim(message)) between 1 and 800),
    closed_at timestamptz not null
);

create table pilot_recovery (
    token_hash bytea primary key check (octet_length(token_hash) = 32),
    trader_id text not null references pilot_member,
    issued_by text not null references web_account(username),
    issued_at timestamptz not null,
    expires_at timestamptz not null check (expires_at > issued_at),
    superseded boolean not null default false,
    used_at timestamptz
);
create unique index one_active_pilot_recovery on pilot_recovery(trader_id) where used_at is null and not superseded;

create table pilot_audit (
    id bigint generated always as identity primary key,
    actor text not null references web_account(username),
    action text not null check (action in ('START', 'PAUSE', 'RESUME', 'RECOVERY_ISSUED', 'PASSWORD_RESET')),
    subject text references pilot_member,
    occurred_at timestamptz not null
);
create trigger immutable_pilot_audit before update or delete or truncate on pilot_audit
for each statement execute function prevent_history_rewrite();
create trigger immutable_pilot_invite before update or delete or truncate on pilot_invite
for each statement execute function prevent_history_rewrite();
create trigger immutable_pilot_support_case before update or delete or truncate on pilot_support_case
for each statement execute function prevent_history_rewrite();
create trigger immutable_pilot_support_reply before update or delete or truncate on pilot_support_reply
for each statement execute function prevent_history_rewrite();
