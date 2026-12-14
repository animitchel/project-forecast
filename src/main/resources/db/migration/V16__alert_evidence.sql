-- Existing episodes predate evidence capture. Only the opening insert may set it.
alter table liquidity_alert add column evidence text check (length(evidence) between 1 and 512);
grant insert(evidence) on liquidity_alert to forecast_app;
