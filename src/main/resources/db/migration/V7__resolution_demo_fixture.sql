insert into market (id, category, question, closes_at, publication_state)
values ('resolution-harbour', 'ECONOMICS', 'Will the Harbour Gauge reach 120?', '2100-01-01 00:00:00+00', 'OPEN');

insert into market_rule(market_id, evidence_source, rule_text)
values ('resolution-harbour', 'Harbour Office gauge bulletin',
        'YES if the first scheduled gauge bulletin after cutoff records at least 120. Otherwise NO. If the primary report is unavailable at the evidence deadline, use the Port Authority mirror. If both are unavailable or the report confirms cancellation, the result is eligible for VOID.');

insert into resolution_terms(market_id, fallback_source, evidence_deadline)
values ('resolution-harbour', 'Port Authority mirror bulletin', '2100-01-02 00:00:00+00');

insert into credit_account(id) values ('collateral/resolution-harbour');
