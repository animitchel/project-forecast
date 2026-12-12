\getenv migration_password FORECAST_MIGRATION_PASSWORD
\getenv runtime_password FORECAST_DB_PASSWORD
create role forecast login password :'migration_password';
create role forecast_app login password :'runtime_password';
alter database forecast owner to forecast;
revoke all on database forecast from public;
grant connect on database forecast to forecast_app;
revoke all on schema public from public;
