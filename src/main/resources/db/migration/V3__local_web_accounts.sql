create table web_account (
    username text primary key,
    password_hash text not null,
    role text not null check (role = 'TRADER'),
    trader_id text unique not null references trader,
    check (username = trader_id)
);
