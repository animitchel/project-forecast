create table trader (
    id text primary key,
    eligible boolean not null
);

create table market (
    id text primary key,
    category text not null check (category in ('POLITICS', 'SPORTS', 'ENTERTAINMENT', 'ECONOMICS')),
    question text not null,
    closes_at timestamptz not null,
    closed boolean not null default false,
    sequence bigint not null default 0
);

create table credit_account (
    id text primary key,
    balance bigint not null default 0,
    check (case when id = 'issuance' then balance <= 0 else balance >= 0 end)
);

-- Each row is an atomic two-sided posting in the only asset unit, virtual credits.
create table credit_journal (
    id bigint generated always as identity primary key,
    debit_account text not null references credit_account,
    credit_account text not null references credit_account,
    amount bigint not null check (amount > 0),
    market_id text references market,
    command_sequence bigint,
    reason text not null,
    check (debit_account <> credit_account),
    check ((market_id is null) = (command_sequence is null))
);

create table position (
    market_id text not null references market,
    trader_id text not null references trader,
    outcome text not null check (outcome in ('YES', 'NO')),
    available bigint not null default 0 check (available >= 0),
    reserved bigint not null default 0 check (reserved >= 0),
    primary key (market_id, trader_id, outcome)
);

create table trade_command (
    audit_id bigint generated always as identity unique,
    market_id text not null references market,
    sequence bigint not null,
    actor text not null references trader,
    operation text not null check (operation in ('MINT', 'MERGE', 'ORDER', 'CANCEL', 'CLOSE')),
    request_key text not null,
    outcome text not null,
    side text not null,
    price integer not null,
    quantity bigint not null,
    order_sequence bigint not null,
    accepted_at timestamptz not null,
    result bigint not null,
    primary key (market_id, sequence),
    unique (market_id, actor, operation, request_key)
);

alter table credit_journal add foreign key (market_id, command_sequence)
    references trade_command (market_id, sequence) deferrable initially deferred;

create table trade_order (
    market_id text not null references market,
    sequence bigint not null,
    trader_id text not null references trader,
    outcome text not null check (outcome in ('YES', 'NO')),
    side text not null check (side in ('BUY', 'SELL')),
    price integer not null check (price between 1 and 99),
    quantity bigint not null check (quantity between 1 and 1000000),
    remaining bigint not null check (remaining >= 0 and remaining <= quantity),
    status text not null check (status in ('OPEN', 'FILLED', 'CANCELLED')),
    check ((status = 'OPEN') = (remaining > 0)),
    primary key (market_id, sequence),
    foreign key (market_id, sequence) references trade_command (market_id, sequence)
        deferrable initially deferred
);

create index trade_order_open_book on trade_order (market_id, outcome, side, price, sequence)
    where status = 'OPEN';

create table trade_fill (
    market_id text not null,
    taker_sequence bigint not null,
    maker_sequence bigint not null,
    price integer not null check (price between 1 and 99),
    quantity bigint not null check (quantity > 0),
    primary key (market_id, taker_sequence, maker_sequence),
    check (taker_sequence > maker_sequence),
    foreign key (market_id, taker_sequence) references trade_order (market_id, sequence),
    foreign key (market_id, maker_sequence) references trade_order (market_id, sequence)
);

create function prevent_history_rewrite() returns trigger language plpgsql as $$
begin
    raise exception 'Trading history is append-only';
end;
$$;

create trigger immutable_credit_journal before update or delete or truncate on credit_journal
for each statement execute function prevent_history_rewrite();
create trigger immutable_trade_command before update or delete or truncate on trade_command
for each statement execute function prevent_history_rewrite();
create trigger immutable_trade_fill before update or delete or truncate on trade_fill
for each statement execute function prevent_history_rewrite();
