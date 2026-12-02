insert into trader (id, eligible) values ('alice', true), ('bob', true), ('maintenance', false);

insert into market (id, category, question, closes_at) values
    ('fictional-election', 'POLITICS', 'Will Party A win the fictional island election?', '2100-01-01 00:00:00+00'),
    ('fictional-final', 'SPORTS', 'Will the River Foxes win the fictional cup final?', '2100-01-01 00:00:00+00'),
    ('fictional-award', 'ENTERTAINMENT', 'Will Blue Horizon win the fictional film award?', '2100-01-01 00:00:00+00'),
    ('fictional-index', 'ECONOMICS', 'Will the fictional basket index reach 120 at its next release?', '2100-01-01 00:00:00+00');

insert into credit_account (id, balance) values
    ('issuance', -2000), ('available/alice', 1000), ('available/bob', 1000),
    ('reserved/alice', 0), ('reserved/bob', 0);
insert into credit_account (id)
    select 'collateral/' || id from market;
insert into credit_journal (debit_account, credit_account, amount, reason) values
    ('issuance', 'available/alice', 1000, 'FIXTURE_GRANT'),
    ('issuance', 'available/bob', 1000, 'FIXTURE_GRANT');
