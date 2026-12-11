-- Agreements enter the client-by-service report on their recorded date. Entries use their business period.
alter table fcms_service_agreements add column recorded_at timestamptz not null default current_timestamp;
create index fcms_agreement_service_clients on fcms_service_agreements(service_id,client_key,recorded_at);
create index fcms_entry_service_clients on fcms_service_entries(service_id,client_key,period_start);
