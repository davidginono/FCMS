alter table gl_periods drop constraint gl_periods_state_check;
alter table gl_periods add constraint gl_periods_state_check check (state in ('DRAFT','OPEN','CLOSED'));
alter table gl_periods drop constraint gl_periods_daterange_excl;
alter table gl_periods add constraint gl_periods_posting_dates_excl
    exclude using gist (daterange(starts_on, ends_on, '[]') with &&)
    where (state in ('OPEN','CLOSED'));

-- Existing historical imports may still supply OPEN explicitly or use the legacy default.
-- Application creation always supplies DRAFT, with an idempotency key.
alter table gl_periods add column create_key uuid, add column create_hash char(64),
    add constraint gl_period_create_key_hash check ((create_key is null) = (create_hash is null)),
    add constraint gl_period_create_key_unique unique (created_by, create_key);

create or replace function fcms_gl_period_guard() returns trigger language plpgsql as $$
begin
    if TG_OP='DELETE' then raise exception 'Periods cannot be deleted' using errcode='23514'; end if;
    if row(new.created_by,new.create_key,new.create_hash) is distinct from row(old.created_by,old.create_key,old.create_hash)
        or (old.state<>'DRAFT' or new.state<>'DRAFT')
            and row(new.starts_on,new.ends_on,new.name) is distinct from row(old.starts_on,old.ends_on,old.name)
    then raise exception 'Period identity or opened dates are immutable' using errcode='23514'; end if;
    if new.state is distinct from old.state
        and not ((old.state='DRAFT' and new.state='OPEN')
            or (old.state='OPEN' and new.state='CLOSED')
            or (old.state='CLOSED' and new.state='OPEN'))
    then raise exception 'Invalid financial period transition' using errcode='23514'; end if;
    if new.state='CLOSED' and exists(select 1 from gl_journals where period_id=new.id and state in ('DRAFT','SUBMITTED'))
    then raise exception 'Unresolved journals prevent closing' using errcode='P6501'; end if;
    return new;
end; $$;

create or replace function fcms_gl_period_coverage_guard() returns trigger language plpgsql as $$
begin
    if new.state='CLOSED' then
        perform pg_advisory_xact_lock(hashtextextended('FCMS_FINANCE_PERIOD_CLOSE',0));
        if not exists(select 1 from gl_books where state='APPROVED' and (opening_mode='ZERO'
            or exists(select 1 from gl_journals where kind='OPENING' and state='POSTED')))
        then raise exception 'Approved books and opening evidence are required' using errcode='P6502'; end if;
        if exists(select 1 from gl_source_coverage where (source_date is null or source_date<=new.ends_on)
            and coverage not in ('POSTED','OPENING_COVERED'))
        then raise exception 'Unposted or unverified operational sources prevent closing' using errcode='P6503'; end if;
    end if;
    if new.state is distinct from old.state and not exists(select 1 from finance_gl_closed_dates
        where period_id=new.id and starts_on=new.starts_on and ends_on=new.ends_on and closed=(new.state='CLOSED'))
    then raise exception 'Finance date guard must match the period state' using errcode='23514'; end if;
    return new;
end; $$;

create function fcms_gl_journal_period_draft_guard() returns trigger language plpgsql as $$
begin
    if (select state from gl_periods where id=new.period_id for share)='DRAFT'
    then raise exception 'Journal cannot reference a draft financial period' using errcode='23514'; end if;
    return new;
end; $$;
create trigger gl_journal_period_draft_guard before insert or update of period_id on gl_journals
    for each row execute function fcms_gl_journal_period_draft_guard();

-- IAM administrators explicitly assign the restored capability.
insert into claims(name) values ('accounting.period.close') on conflict do nothing;
