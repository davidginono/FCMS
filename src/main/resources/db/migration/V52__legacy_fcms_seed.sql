-- Absent joining dates are retained only on imported SACCOS profiles.
alter table saccos alter column entry_date drop not null;
alter table saccos add column legacy_joining_date_unknown boolean not null default false;
alter table saccos add constraint saccos_legacy_joining_date_ck
    check (legacy_joining_date_unknown = (entry_date is null));

create table legacy_seed_batches (
    fingerprint char(64) primary key check (fingerprint ~ '^[0-9a-f]{64}$'),
    row_count integer not null check (row_count > 0),
    imported_at timestamptz not null default current_timestamp
);

create table legacy_seed_records (
    fingerprint char(64) not null references legacy_seed_batches(fingerprint),
    source_table varchar(48) not null,
    source_key varchar(100) not null,
    disposition varchar(16) not null check (disposition in ('imported','matched','history','excluded')),
    target_key varchar(100),
    evidence jsonb not null default '{}' check (jsonb_typeof(evidence) = 'object'),
    primary key (fingerprint, source_table, source_key)
);

create table legacy_finance_history (
    fingerprint char(64) not null,
    source_table varchar(48) not null check (source_table in ('expenses','income','petty_cash','cloud_backup','bulk_sms')),
    source_key varchar(100) not null,
    recorded_date date,
    financial_year varchar(100),
    status varchar(100),
    category varchar(255),
    description text not null,
    reference varchar(255),
    counterparty varchar(255),
    actor_id bigint references users(id),
    amount_in numeric,
    amount_out numeric,
    units_in bigint,
    units_out bigint,
    stock_before bigint,
    stock_after bigint,
    primary key (fingerprint, source_table, source_key),
    foreign key (fingerprint, source_table, source_key)
        references legacy_seed_records(fingerprint, source_table, source_key)
);

create index legacy_finance_history_register_idx
    on legacy_finance_history (source_table, recorded_date desc nulls last, source_key);

create function fcms_legacy_seed_history_guard() returns trigger language plpgsql as $$
begin
    raise exception 'Legacy import evidence is retained' using errcode = '23514';
end;
$$;

create trigger legacy_seed_batch_guard before update or delete on legacy_seed_batches
    for each row execute function fcms_legacy_seed_history_guard();
create trigger legacy_seed_record_guard before update or delete on legacy_seed_records
    for each row execute function fcms_legacy_seed_history_guard();
create trigger legacy_finance_history_guard before update or delete on legacy_finance_history
    for each row execute function fcms_legacy_seed_history_guard();
