-- Practice questions have no exchange market ID, account, payout or resolution.
create table discovery_event (
    id text primary key,
    published_at timestamptz not null default statement_timestamp(),
    cutoff timestamptz not null
);

insert into discovery_event (id, cutoff) values
    ('afcon-27', '2027-06-18 20:00+01'),
    ('ngx-26', '2026-12-30 18:00+01'),
    ('president-27', '2027-01-15 18:00+01'),
    ('asake-27', '2027-02-06 20:00+01'),
    ('mpc-309', '2027-02-21 18:00+01'),
    ('ayra-27', '2027-02-06 20:00+01'),
    ('governors-27', '2027-02-05 18:00+01'),
    ('falcons-27', '2027-06-22 18:00+01');

create table discovery_pick (
    trader_id text not null references trader,
    event_id text not null references discovery_event,
    answer boolean not null,
    picked_at timestamptz not null,
    primary key (trader_id, event_id)
);

create table discovery_profile (
    trader_id text primary key references trader,
    visible boolean not null
);

create table discovery_follow (
    follower text not null references trader,
    target text not null references discovery_profile,
    primary key (follower, target),
    check (follower <> target)
);

grant select on discovery_event to forecast_app;
grant select, insert on discovery_pick, discovery_profile to forecast_app;
grant update (visible) on discovery_profile to forecast_app;
grant select, insert, delete on discovery_follow to forecast_app;
