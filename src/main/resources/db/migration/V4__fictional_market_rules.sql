create table market_rule (
    market_id text primary key references market,
    version integer not null default 1 check (version > 0),
    evidence_source text not null check (char_length(btrim(evidence_source)) between 1 and 240),
    rule_text text not null check (char_length(btrim(rule_text)) between 1 and 4000)
);

insert into market_rule (market_id, evidence_source, rule_text) values
    ('fictional-election', 'Fictional Island Elections Office final bulletin',
     'YES if the final bulletin names Party A the winner of the fictional island election. NO if it names another winner. Cancellation or no certified result would be referred for void review.'),
    ('fictional-final', 'Fictional Cup organiser final match report',
     'YES if the final report names the River Foxes cup winners after all applicable extra time and tiebreakers. NO if the other club wins. An abandoned final without a winner would be referred for void review.'),
    ('fictional-award', 'Fictional Awards organiser results bulletin',
     'YES if the results bulletin lists Blue Horizon as a winner of the fictional best film award. NO if the bulletin names a different winner and omits Blue Horizon. No award would be referred for void review.'),
    ('fictional-index', 'Fictional Statistics Office first-release bulletin',
     'YES if the published fictional basket index is at least 120 in the first scheduled release after trading closes. NO if it is strictly below 120. Later revisions do not count. A cancelled release would be referred for void review.');

create trigger immutable_market_rule before update or delete or truncate on market_rule
for each statement execute function prevent_history_rewrite();
