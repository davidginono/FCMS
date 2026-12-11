create table gl_sms_stock_adjustments (
    id bigint generated always as identity primary key,
    effective_date date not null,
    reference varchar(100) not null check(length(btrim(reference))>0),
    reason varchar(500) not null check(length(btrim(reason))>0),
    units_delta bigint not null check(units_delta<>0 and units_delta between -1000000000 and 1000000000),
    units_after bigint check(units_after>=0),
    reverses_id bigint references gl_sms_stock_adjustments(id),
    maker_id bigint not null references users(id),
    checker_id bigint references users(id),
    check_reason varchar(500),
    request_key uuid not null,
    state varchar(12) not null default 'SUBMITTED' check(state in ('SUBMITTED','POSTED','REJECTED')),
    unique(maker_id,request_key),
    check((state='SUBMITTED')=(checker_id is null)),
    check(checker_id is null or checker_id<>maker_id),
    check((state='POSTED')=(units_after is not null))
);
create unique index gl_sms_stock_adjustment_reversal_once on gl_sms_stock_adjustments(reverses_id)
    where reverses_id is not null and state<>'REJECTED';

create function fcms_sms_adjustment_guard() returns trigger language plpgsql as $$
begin
    if tg_op='DELETE' or old.state<>'SUBMITTED' or new.state not in ('POSTED','REJECTED')
       or (to_jsonb(old)-array['state','checker_id','check_reason','units_after'])
          <> (to_jsonb(new)-array['state','checker_id','check_reason','units_after'])
    then raise exception 'Stock adjustment evidence is retained' using errcode='23514'; end if;
    return new;
end $$;
create trigger gl_sms_adjustment_guard before update or delete on gl_sms_stock_adjustments
    for each row execute function fcms_sms_adjustment_guard();

create view fcms_bulk_sms_register as
    select id,kind,transaction_date,description,category,reference,payment_mode,amount_delta,
           units_delta,balance_after,units_after,actor_id,reversal_of,client_id,
           null::bigint as sms_journal_id,null::bigint as sms_adjustment_id,''::varchar as link_kind,
           0 as movement_ordinal,''::varchar as voucher_client
    from ledger_entries where kind='BULK'
    union all
    select j.id,'BULK',j.effective_date,r.description,
           case when s.operation='SMS_IN' then 'STOCK_PURCHASE' else 'CLIENT_SALE' end,
           j.reference,'',m.amount_delta,m.units_delta,0,m.units_after,j.maker_id,null,null,
           j.id,null,j.kind,s.ordinal,coalesce(v.client_name,'')
    from gl_sms_posted_movements m join gl_journals j on j.id=m.journal_id and j.state='POSTED'
    join gl_service_voucher_rows s on s.journal_id=coalesce(j.reverses_id,j.id) and s.ordinal=m.ordinal
    join gl_voucher_rows r on r.journal_id=s.journal_id and r.ordinal=s.ordinal
    join gl_vouchers v on v.journal_id=s.journal_id
    union all
    select a.id,'BULK',a.effective_date,a.reason,'SMS_ADJUSTMENT',a.reference,'',0,a.units_delta,
           0,a.units_after,a.maker_id,null,null,null,a.id,'ADJUSTMENT',0,''
    from gl_sms_stock_adjustments a where a.state='POSTED';
