alter table gl_activities
    add column client_mode varchar(12) not null default 'NONE'
        check (client_mode in ('NONE','CLIENT','FEE','COST','CREDIT','SMS')),
    add column receivable_account_id bigint unique references gl_accounts(id),
    add constraint activity_fee_account_required
        check ((client_mode='FEE')=(receivable_account_id is not null));

create table gl_service_voucher_rows (
    journal_id bigint not null,
    ordinal integer not null,
    activity_id bigint not null references gl_activities(id),
    client_key varchar(60) not null,
    operation varchar(12) not null check (operation in ('CHARGE','SETTLEMENT','COST','CREDIT','SMS_IN','SMS_OUT')),
    financial_year_id bigint references financial_year(id),
    receivable_account_id bigint references gl_accounts(id),
    units bigint not null default 0 check (units between 0 and 1000000000),
    primary key (journal_id,ordinal),
    foreign key (journal_id,ordinal) references gl_voucher_rows(journal_id,ordinal),
    check ((operation in ('CHARGE','SETTLEMENT'))=(financial_year_id is not null)),
    check ((operation in ('CHARGE','SETTLEMENT'))=(receivable_account_id is not null)),
    check (units=0 or operation in ('SMS_IN','SMS_OUT'))
);
create index gl_service_voucher_client_fee
    on gl_service_voucher_rows(activity_id,financial_year_id,client_key,journal_id)
    where operation in ('CHARGE','SETTLEMENT');
create index gl_service_voucher_activity_report
    on gl_service_voucher_rows(activity_id,journal_id);
create trigger gl_service_voucher_rows_retained before update or delete on gl_service_voucher_rows
    for each row execute function fcms_gl_evidence_guard();

create function fcms_service_activity_guard() returns trigger language plpgsql as $$
begin
    if row(old.client_mode,old.receivable_account_id) is distinct from row(new.client_mode,new.receivable_account_id)
        and exists (select 1 from gl_service_voucher_rows where activity_id=old.id)
    then raise exception 'Captured service activity configuration is immutable' using errcode='23514';
    end if;
    return new;
end $$;
create trigger gl_service_activity_guard before update on gl_activities
    for each row execute function fcms_service_activity_guard();

create function fcms_service_voucher_capture_guard() returns trigger language plpgsql as $$
declare
    captured record;
begin
    select j.state,j.kind,v.client_key,r.activity_id,r.debit_account_id,r.credit_account_id,
           a.client_mode,a.receivable_account_id as configured_receivable
        into captured
        from gl_voucher_rows r join gl_vouchers v using(journal_id)
        join gl_journals j on j.id=v.journal_id join gl_activities a on a.id=r.activity_id
        where r.journal_id=new.journal_id and r.ordinal=new.ordinal;
    if captured.state is distinct from 'DRAFT' or captured.activity_id is distinct from new.activity_id
       or captured.client_key is distinct from new.client_key or
       (new.operation='CHARGE' and (captured.kind<>'JOURNAL' or captured.client_mode<>'FEE'
            or new.receivable_account_id is distinct from captured.configured_receivable
            or new.receivable_account_id is distinct from captured.debit_account_id)) or
       (new.operation='SETTLEMENT' and (captured.kind<>'RECEIPT' or captured.client_mode<>'FEE'
            or new.receivable_account_id is distinct from captured.configured_receivable
            or new.receivable_account_id is distinct from captured.credit_account_id)) or
       (new.operation='COST' and (captured.kind<>'PAYMENT' or captured.client_mode<>'COST')) or
       (new.operation='CREDIT' and (captured.kind<>'RECEIPT' or captured.client_mode<>'CREDIT')) or
       (new.operation='SMS_IN' and (captured.kind<>'PAYMENT' or captured.client_mode<>'SMS')) or
       (new.operation='SMS_OUT' and (captured.kind<>'RECEIPT' or captured.client_mode<>'SMS'))
    then raise exception 'Invalid captured service evidence' using errcode='23514';
    end if;
    if new.operation not in ('SMS_IN','SMS_OUT')
       and new.client_key !~ '^(saccos|amcos|unions|microfinance):[1-9][0-9]{0,17}$'
    then raise exception 'Service requires a client' using errcode='23514';
    end if;
    return new;
end $$;
create trigger gl_service_voucher_capture_guard before insert on gl_service_voucher_rows
    for each row execute function fcms_service_voucher_capture_guard();

create view gl_service_fee_movements as
    select s.activity_id,s.client_key,s.financial_year_id,s.receivable_account_id,
           j.id as journal_id,j.effective_date,
           case when s.operation='CHARGE' then v.amount*movement.direction else 0 end as expected,
           case when s.operation='SETTLEMENT' then v.amount*movement.direction else 0 end as received
    from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
    cross join lateral (
        select s.journal_id,1
        union all
        select r.id,-1 from gl_journals r where r.reverses_id=s.journal_id and r.state='POSTED'
    ) movement(id,direction)
    join gl_journals j on j.id=movement.id and j.state='POSTED'
    where s.operation in ('CHARGE','SETTLEMENT');

create table gl_sms_posted_movements (
    journal_id bigint not null references gl_journals(id),
    ordinal integer not null,
    amount_delta numeric(14,2) not null,
    units_delta bigint not null,
    units_after bigint not null check (units_after>=0),
    primary key (journal_id,ordinal)
);
create trigger gl_sms_posted_movements_retained before update or delete on gl_sms_posted_movements
    for each row execute function fcms_gl_evidence_guard();

create function fcms_service_post_guard() returns trigger language plpgsql as $$
declare
    source_id bigint := coalesce(new.reverses_id,new.id);
    direction integer := case when new.reverses_id is null then 1 else -1 end;
    fee record;
    sms record;
    expected numeric;
    received numeric;
    last_date date;
    stock bigint;
begin
    if new.state<>'POSTED' or old.state='POSTED' then return new; end if;
    if exists (
        select 1 from gl_lines l join gl_activities a on a.receivable_account_id=l.account_id
        where l.journal_id=new.id and
          (case when l.debit>0 then l.debit else -l.credit end) is not null
        group by l.account_id
        having sum(l.debit-l.credit)<>coalesce((
            select sum(case s.operation when 'CHARGE' then v.amount else -v.amount end)*direction
            from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
            where s.journal_id=source_id and s.receivable_account_id=l.account_id
        ),0) or count(*)<>(
            select count(*) from gl_service_voucher_rows s
            where s.journal_id=source_id and s.receivable_account_id=l.account_id
        )
    ) then raise exception 'Receivables require configured fee vouchers' using errcode='23514'; end if;

    for fee in
        select s.activity_id,s.financial_year_id,s.client_key,
               sum(case when s.operation='CHARGE' then v.amount else 0 end)*direction as charge,
               sum(case when s.operation='SETTLEMENT' then v.amount else 0 end)*direction as settlement,
               count(*) filter (where s.operation='CHARGE') as charge_count
        from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
        where s.journal_id=source_id and s.operation in ('CHARGE','SETTLEMENT')
        group by s.activity_id,s.financial_year_id,s.client_key
        order by s.activity_id,s.financial_year_id,s.client_key
    loop
        perform pg_advisory_xact_lock(hashtextextended(
            'FCMS_SERVICE_FEE/'||fee.activity_id||'/'||fee.financial_year_id||'/'||fee.client_key,0));
        select coalesce(sum(m.expected),0),coalesce(sum(m.received),0),max(m.effective_date)
          into expected,received,last_date from gl_service_fee_movements m
          where m.activity_id=fee.activity_id and m.financial_year_id=fee.financial_year_id
              and m.client_key=fee.client_key;
        if new.effective_date<last_date or fee.charge_count>1
           or (fee.charge>0 and expected<>0)
           or (fee.charge<0 and received<>0)
           or expected+fee.charge<0 or received+fee.settlement<0
           or received+fee.settlement>expected+fee.charge
        then raise exception 'Fee journal conflicts with the posted receivable' using errcode='23514'; end if;
    end loop;

    if exists(select 1 from gl_service_voucher_rows where journal_id=source_id and operation in ('SMS_IN','SMS_OUT')) then
        select units into strict stock from ledger_accounts where kind='BULK' for update;
        for sms in
            select s.ordinal,v.amount*direction*case when s.operation='SMS_IN' then -1 else 1 end as cash,
                   s.units*direction*case when s.operation='SMS_IN' then 1 else -1 end as units
            from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
            where s.journal_id=source_id and s.operation in ('SMS_IN','SMS_OUT')
            order by s.ordinal
        loop
            stock := stock+sms.units;
            if stock<0 then raise exception 'Insufficient SMS units' using errcode='23514'; end if;
            insert into gl_sms_posted_movements values(new.id,sms.ordinal,sms.cash,sms.units,stock);
        end loop;
        update ledger_accounts set units=stock,version=version+1 where kind='BULK';
    end if;
    return new;
end $$;
create trigger gl_service_post_guard before update of state on gl_journals
    for each row execute function fcms_service_post_guard();
