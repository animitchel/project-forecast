-- CAF's 11 December 2026 draw report contradicts the original qualification premise.
-- Preserve the question ID and any picks. This is not a reviewed result.
update discovery_event set cutoff=least(cutoff, statement_timestamp()) where id='falcons-27';
