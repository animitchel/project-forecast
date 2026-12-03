alter table resolution_terms
    add column winning_payout integer not null default 100 check (winning_payout = 100),
    add column void_payout integer not null default 50 check (void_payout = 50),
    add column challenge_hours integer not null default 48 check (challenge_hours = 48);
