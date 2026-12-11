alter table fcms_clients add column client_key varchar(60) generated always as (type_slug||':'||id::text) stored unique;
alter table gl_vouchers drop constraint gl_vouchers_client_key_check,
 add column configured_client_key varchar(60) generated always as
 (case when client_key like 'type-%' then client_key end) stored references fcms_clients(client_key),
 add check(client_key='' or client_key~'^(saccos|amcos|unions|microfinance|others|type-[1-9][0-9]*):[1-9][0-9]{0,17}$');
alter table work_items drop constraint work_items_check2,
 add check(report_client_key is null or (kind='REPORT' and client_id is null and
 report_client_key~'^(amcos|unions|microfinance|others|type-[1-9][0-9]*):[1-9][0-9]{0,17}$')),
 add column configured_client_key varchar(60) generated always as
 (case when report_client_key like 'type-%' then report_client_key end) stored references fcms_clients(client_key);

alter table gl_service_voucher_rows add column service_entry_id bigint references fcms_service_entries(id);
alter table gl_service_voucher_rows drop constraint gl_service_voucher_rows_operation_check,
 drop constraint gl_service_voucher_rows_check, drop constraint gl_service_voucher_rows_check1;
alter table gl_service_voucher_rows
 add check(operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT','COST','CREDIT','SMS_IN','SMS_OUT')),
 add check((operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT'))=(financial_year_id is not null)),
 add check((operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT'))=(receivable_account_id is not null));

create view fcms_service_movements as
 select s.client_key,coalesce(e.service_id,sa.service_id) service_id,s.activity_id,s.service_entry_id,
 s.financial_year_id,s.operation,s.ordinal,j.id journal_id,v.journal_id source_id,j.effective_date,
 v.amount * movement.direction amount,v.debit_account_id,v.credit_account_id
 from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
 left join fcms_service_entries e on e.id=s.service_entry_id
 left join fcms_service_activities sa on sa.activity_id=s.activity_id
 cross join lateral (select s.journal_id,1 union all
    select r.id,-1 from gl_journals r where r.reverses_id=s.journal_id and r.state='POSTED') movement(id,direction)
 join gl_journals j on j.id=movement.id and j.state='POSTED';

create or replace view gl_service_fee_movements as
 select activity_id,client_key,financial_year_id,
 case when operation='CHARGE' then debit_account_id else credit_account_id end receivable_account_id,
 journal_id,effective_date,case when operation='CHARGE' then amount else 0 end expected,
 case when operation in ('SETTLEMENT','APPLY_CREDIT') then amount else 0 end received, service_entry_id
 from fcms_service_movements where operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT');
create or replace function fcms_service_voucher_capture_guard() returns trigger language plpgsql as $$
declare
    captured record;
begin
    select j.state,j.kind,v.client_key,r.activity_id,r.debit_account_id,r.credit_account_id,r.amount,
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
       (new.operation='APPLY_CREDIT' and (captured.kind<>'JOURNAL' or captured.client_mode<>'FEE'
            or new.receivable_account_id is distinct from captured.configured_receivable
            or new.receivable_account_id is distinct from captured.credit_account_id
            or not exists(select 1 from gl_accounts where id=captured.debit_account_id and classification='LIABILITY'))) or
       (new.operation='COST' and (captured.kind<>'PAYMENT' or captured.client_mode<>'COST')) or
       (new.operation='CREDIT' and (captured.kind<>'RECEIPT' or captured.client_mode<>'CREDIT')) or
       (new.operation='SMS_IN' and (captured.kind<>'PAYMENT' or captured.client_mode<>'SMS')) or
       (new.operation='SMS_OUT' and (captured.kind<>'RECEIPT' or captured.client_mode<>'SMS'))
    then raise exception 'Invalid captured service evidence' using errcode='23514';
    end if;
    if new.operation='CHARGE' and new.service_entry_id is null and
       exists(select 1 from fcms_service_activities where activity_id=new.activity_id)
    then raise exception 'A configured service charge requires its billing entry' using errcode='23514'; end if;
    if new.service_entry_id is not null and not exists (
       select 1 from fcms_service_entries e join fcms_service_activities a on a.activity_id=new.activity_id
       where e.id=new.service_entry_id and e.client_key=new.client_key
         and (new.operation='COST' or (a.service_id=e.service_id and e.financial_year_id=new.financial_year_id))
         and (new.operation<>'CHARGE' or e.agreed_fee=captured.amount))
    then raise exception 'Invalid service entry' using errcode='23514'; end if;
    if new.operation not in ('SMS_IN','SMS_OUT') and not exists (
        select 1 from client_profile_directory d where d.client_key=new.client_key
          and (new.operation in ('SETTLEMENT','APPLY_CREDIT') or
               (new.service_entry_id is not null and new.operation='COST') or
               exists(select 1 from fcms_service_activities a join fcms_service_types st using(service_id)
                      join fcms_catalog t on t.id=st.type_id where a.activity_id=new.activity_id and t.slug=d.category)
               or (d.category in ('saccos','amcos','unions','microfinance')
                   and not exists(select 1 from fcms_service_activities where activity_id=new.activity_id))
               or (new.operation='CREDIT' and exists(select 1 from fcms_service_types st
                    join fcms_catalog t on t.id=st.type_id where t.slug=d.category))))
    then raise exception 'Ineligible client' using errcode='23514'; end if;
    return new;
end $$;
create or replace function fcms_service_post_guard() returns trigger language plpgsql as $$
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

    -- Aliases or multiple approved activities for one service share the billing obligation.
    for fee in
        select e.id,e.client_key,e.service_id,e.basis,e.financial_year_id,
               count(*) as charges,sum(v.amount)*direction as delta
        from gl_service_voucher_rows s join fcms_service_entries e on e.id=s.service_entry_id
        join gl_voucher_rows v using(journal_id,ordinal)
        where s.journal_id=source_id and s.operation='CHARGE' group by e.id order by e.id
    loop
        perform pg_advisory_xact_lock(hashtextextended('FCMS_BILLING_ENTRY/'||fee.id,0));
        if fee.delta>0 and (fee.charges<>1 or exists(
            select 1 from fcms_service_movements m where m.operation='CHARGE'
            and (m.service_entry_id=fee.id or (fee.basis='YEAR' and m.service_entry_id is null
              and m.financial_year_id=fee.financial_year_id and m.client_key=fee.client_key and m.service_id=fee.service_id))
            group by m.activity_id having sum(m.amount)>0))
        then raise exception 'This billing entry already has a posted charge' using errcode='23514'; end if;
    end loop;
    for fee in
        select s.service_entry_id,s.activity_id,s.financial_year_id,s.client_key,
               sum(case when s.operation='CHARGE' then v.amount else 0 end)*direction as charge,
               sum(case when s.operation='SETTLEMENT' then v.amount else 0 end)*direction as settlement,
               count(*) filter (where s.operation='CHARGE') as charge_count
        from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
        where s.journal_id=source_id and s.operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT')
        group by s.activity_id,s.financial_year_id,s.client_key,s.service_entry_id
        order by s.activity_id,s.financial_year_id,s.client_key,s.service_entry_id
    loop
        perform pg_advisory_xact_lock(hashtextextended(
            'FCMS_SERVICE_FEE/'||fee.activity_id||'/'||fee.financial_year_id||'/'||fee.client_key,0));
        select coalesce(sum(m.expected),0),coalesce(sum(m.received),0),max(m.effective_date)
          into expected,received,last_date from gl_service_fee_movements m
          where m.activity_id=fee.activity_id and m.financial_year_id=fee.financial_year_id
              and m.client_key=fee.client_key and m.service_entry_id is not distinct from fee.service_entry_id;
        if new.effective_date<last_date or fee.charge_count>1
           or (fee.charge>0 and expected<>0)
           or (fee.charge<0 and received<>0)
           or expected+fee.charge<0 or received+fee.settlement<0
           or received+fee.settlement>expected+fee.charge
        then raise exception 'Fee journal conflicts with the posted receivable' using errcode='23514'; end if;
    end loop;

    for fee in select s.client_key, case when operation='CREDIT' then v.credit_account_id else v.debit_account_id end account_id,
          sum(case when operation='CREDIT' then v.amount else -v.amount end)*direction delta
          from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
          where s.journal_id=source_id and operation in ('CREDIT','APPLY_CREDIT')
          group by 1,2 order by 1,2
    loop
        perform pg_advisory_xact_lock(hashtextextended('FCMS_CLIENT_CREDIT/'||fee.client_key||'/'||fee.account_id,0));
        select coalesce(sum(case when operation='CREDIT' then amount else -amount end),0),max(effective_date)
          into received,last_date from fcms_service_movements where client_key=fee.client_key
          and ((operation='CREDIT' and credit_account_id=fee.account_id)
              or (operation='APPLY_CREDIT' and debit_account_id=fee.account_id));
        if new.effective_date<last_date or received+fee.delta<0 then
            raise exception 'Insufficient client credit' using errcode='23514';
        end if;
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

alter table client_import_batches drop constraint client_import_batches_category_check,
 add foreign key(category) references fcms_catalog(slug);
alter table client_import_clients drop constraint client_import_clients_category_check,
 add foreign key(category) references fcms_catalog(slug),
 add column configured_client_key varchar(60) generated always as
 (case when category like 'type-%' then category||':'||client_id end) stored references fcms_clients(client_key);

alter table sales_documents drop constraint sales_documents_client_type_check,
 add check(client_type in ('SACCOS','AMCOS','UNION','MICROFINANCE','OTHER') or client_type~'^type-[1-9][0-9]*$'),
 add column configured_type varchar(20) generated always as (case when client_type like 'type-%' then client_type end)
 stored references fcms_catalog(slug);
