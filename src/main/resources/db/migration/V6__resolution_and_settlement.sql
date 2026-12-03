alter table web_account drop constraint web_account_check1;
alter table web_account add constraint web_account_fixture_role check (
    (role = 'TRADER' and trader_id is not null and totp_secret is null and last_totp_step is null)
    or (role in ('MARKET_AUTHOR', 'MARKET_REVIEWER', 'RESOLVER', 'RESOLUTION_REVIEWER')
        and trader_id is null and totp_secret is not null and octet_length(totp_secret) = 20)
);

create table resolution_terms (
    market_id text primary key references market,
    fallback_source text not null check (char_length(btrim(fallback_source)) between 1 and 240),
    evidence_deadline timestamptz not null
);

create trigger immutable_resolution_terms before update or delete or truncate on resolution_terms
for each statement execute function prevent_history_rewrite();

create table resolution_proposal (
    market_id text not null references resolution_terms,
    version integer not null check (version > 0),
    resolver text not null references web_account(username),
    outcome text not null check (outcome in ('YES', 'NO', 'VOID')),
    source_kind text not null check (source_kind in ('PRIMARY', 'FALLBACK', 'NONE')),
    evidence text not null check (char_length(btrim(evidence)) between 1 and 4000),
    rationale text not null check (char_length(btrim(rationale)) between 1 and 2000),
    proposed_at timestamptz not null,
    primary key (market_id, version),
    check (source_kind <> 'NONE' or outcome = 'VOID')
);

create table resolution_review (
    market_id text not null,
    version integer not null,
    step text not null check (step in ('PUBLISHED', 'FINAL')),
    reviewer text not null references web_account(username),
    reviewed_at timestamptz not null,
    primary key (market_id, version, step),
    foreign key (market_id, version) references resolution_proposal
);
create unique index one_final_resolution on resolution_review(market_id) where step = 'FINAL';

create table resolution_challenge (
    id bigint generated always as identity primary key,
    market_id text not null,
    version integer not null,
    trader_id text not null references trader,
    reason text not null check (char_length(btrim(reason)) between 1 and 2000),
    submitted_at timestamptz not null,
    unique (market_id, version, trader_id),
    foreign key (market_id, version) references resolution_proposal
);

create table challenge_decision (
    challenge_id bigint primary key references resolution_challenge,
    reviewer text not null references web_account(username),
    upheld boolean not null,
    rationale text not null check (char_length(btrim(rationale)) between 1 and 2000),
    decided_at timestamptz not null
);

create table settlement_batch (
    market_id text primary key,
    version integer not null,
    status text not null check (status in ('PROCESSING', 'FAILED', 'SETTLED')),
    collateral bigint not null check (collateral >= 0),
    failure text,
    started_at timestamptz not null,
    finished_at timestamptz,
    final_step text generated always as ('FINAL'::text) stored,
    foreign key (market_id, version, final_step) references resolution_review,
    check ((status = 'FAILED') = (failure is not null)),
    check ((status = 'SETTLED') = (finished_at is not null))
);

create table settlement_item (
    id bigint generated always as identity primary key,
    market_id text not null references settlement_batch,
    trader_id text not null,
    outcome text not null,
    quantity bigint not null check (quantity > 0),
    payout bigint not null check (payout >= 0),
    unique (market_id, trader_id, outcome),
    foreign key (market_id, trader_id, outcome) references position
);

create table settlement_redemption (
    item_id bigint primary key references settlement_item,
    redeemed_at timestamptz not null
);

alter table credit_journal add column settlement_item_id bigint unique references settlement_item;
alter table credit_journal add check ((reason = 'SETTLEMENT') = (settlement_item_id is not null));
alter table credit_journal add check (settlement_item_id is null or market_id is null);

create trigger immutable_resolution_proposal before update or delete or truncate on resolution_proposal
for each statement execute function prevent_history_rewrite();
create trigger immutable_resolution_review before update or delete or truncate on resolution_review
for each statement execute function prevent_history_rewrite();
create trigger immutable_resolution_challenge before update or delete or truncate on resolution_challenge
for each statement execute function prevent_history_rewrite();
create trigger immutable_challenge_decision before update or delete or truncate on challenge_decision
for each statement execute function prevent_history_rewrite();
create trigger immutable_settlement_item before update or delete or truncate on settlement_item
for each statement execute function prevent_history_rewrite();
create trigger immutable_settlement_redemption before update or delete or truncate on settlement_redemption
for each statement execute function prevent_history_rewrite();

create index pending_settlement_batch on settlement_batch(market_id) where status = 'PROCESSING';
create index settlement_item_market on settlement_item(market_id, id);
create index journal_debit_account on credit_journal(debit_account);
create index journal_credit_account on credit_journal(credit_account);
