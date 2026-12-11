-- Migration runs as the schema owner. Only the runtime role gets these grants.
-- Flyway may target the public schema or an isolated synthetic test schema.
do $$
begin
    execute format('grant usage on schema %I to forecast_app', current_schema());
    execute format('grant usage on all sequences in schema %I to forecast_app', current_schema());
end;
$$;

grant select on trader, market, credit_account, credit_journal, position, trade_command, trade_order,
    trade_fill, web_account, market_rule, staff_market_audit, resolution_terms, resolution_proposal,
    resolution_review, resolution_challenge, challenge_decision, settlement_batch, settlement_item,
    settlement_redemption, pilot_rehearsal, pilot_invite, pilot_member, pilot_support_case,
    pilot_support_reply, pilot_recovery, pilot_audit, pilot_pause_incident, pilot_resume_request,
    pilot_resume_decision to forecast_app;

grant insert on trader, market, credit_account, credit_journal, position, trade_command, trade_order,
    trade_fill, web_account, market_rule, staff_market_audit, resolution_terms, resolution_proposal,
    resolution_review, resolution_challenge, challenge_decision, settlement_batch, settlement_item,
    settlement_redemption, pilot_invite, pilot_member, pilot_support_case, pilot_support_reply,
    pilot_recovery, pilot_audit, pilot_pause_incident, pilot_resume_request, pilot_resume_decision to forecast_app;

grant update (sequence, closed, publication_state) on market to forecast_app;
grant update (balance) on credit_account to forecast_app;
grant update (available, reserved) on position to forecast_app;
grant update (remaining, status) on trade_order to forecast_app;
grant update (password_hash, last_totp_step) on web_account to forecast_app;
grant update (status, failure, finished_at) on settlement_batch to forecast_app;
grant update (starts_at, ends_at, paused) on pilot_rehearsal to forecast_app;
grant update (session_revision) on pilot_member to forecast_app;
grant update (superseded, used_at) on pilot_recovery to forecast_app;

-- PostgreSQL row locks require UPDATE on at least one column.
-- The application never updates traders. Permit locking via one column but
-- retain a statement-level guard against actual runtime updates.
create function prevent_runtime_trader_update() returns trigger language plpgsql as $$
begin
    if current_user = 'forecast_app' then
        raise exception 'Runtime trader updates are not permitted' using errcode = '42501';
    end if;
    return null;
end;
$$;
create trigger restricted_runtime_trader before update on trader
for each statement execute function prevent_runtime_trader_update();
grant update (id) on trader to forecast_app;
-- The support-case append-only statement trigger blocks actual updates.
grant update (id) on pilot_support_case to forecast_app;
