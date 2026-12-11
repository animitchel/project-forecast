alter table web_account drop constraint web_account_fixture_role;
alter table web_account add constraint web_account_fixture_role check (
    (role in ('TRADER', 'PILOT_TRADER') and trader_id is not null and totp_secret is null and last_totp_step is null)
    or (role in ('MARKET_AUTHOR', 'MARKET_REVIEWER', 'RESOLVER', 'RESOLUTION_REVIEWER', 'PILOT_OPERATOR', 'PILOT_RESUME_REVIEWER')
        and trader_id is null and totp_secret is not null and octet_length(totp_secret) = 20)
);

-- Leave the existing pause state untouched. A previously paused rehearsal must
-- record a new incident with a reason before the new workflow can resume it.
create table pilot_pause_incident (
    id bigint generated always as identity primary key,
    operator text not null references web_account(username),
    reason text not null check (char_length(btrim(reason)) between 1 and 800),
    paused_at timestamptz not null
);

create table pilot_resume_request (
    id bigint generated always as identity primary key,
    incident_id bigint not null references pilot_pause_incident,
    requester text not null references web_account(username),
    reason text not null check (char_length(btrim(reason)) between 1 and 800),
    requested_at timestamptz not null,
    expires_at timestamptz not null check (expires_at > requested_at),
    unique (id, requester)
);

create table pilot_resume_decision (
    request_id bigint primary key,
    requester text not null,
    reviewer text not null references web_account(username) check (reviewer <> requester),
    approved boolean not null,
    reason text not null check (char_length(btrim(reason)) between 1 and 800),
    decided_at timestamptz not null,
    checked_at timestamptz,
    check ((checked_at is not null) = approved),
    foreign key (request_id, requester) references pilot_resume_request(id, requester)
);

create trigger immutable_pilot_pause_incident before update or delete or truncate on pilot_pause_incident
for each statement execute function prevent_history_rewrite();
create trigger immutable_pilot_resume_request before update or delete or truncate on pilot_resume_request
for each statement execute function prevent_history_rewrite();
create trigger immutable_pilot_resume_decision before update or delete or truncate on pilot_resume_decision
for each statement execute function prevent_history_rewrite();
