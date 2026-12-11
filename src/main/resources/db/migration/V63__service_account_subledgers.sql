-- A group is a permitted template target only. Actual journal lines always use posting accounts.
update gl_accounts set name='Cash and cash equivalents', version=version+1
 where code='111000' and name='Cash and Bank' and depth=3 and parent_id=(select id from gl_accounts where code='110000');
do $$ begin
 if not exists(select 1 from gl_accounts a join gl_accounts p on a.parent_id=p.id
    where a.code='111000' and p.code='110000' and a.active and a.depth=3 and a.classification='ASSET')
 then raise exception 'Missing active cash subgroup 111000'; end if;
end $$;

create function fcms_cash_choice(actual bigint) returns boolean language sql stable as $$
 select exists(select 1 from gl_accounts a join gl_accounts p on p.id=a.parent_id
 where a.id=actual and a.depth=4 and a.cash_account and a.active and p.active and p.code='111000')
$$;
create function fcms_template_matches(configured bigint, actual bigint, money_side boolean)
 returns boolean language sql stable as $$
 select configured=actual or (money_side and exists(select 1 from gl_accounts a
 join gl_accounts p on p.id=a.parent_id where p.id=configured and p.code='111000' and a.id=actual and a.cash_account))
$$;
create or replace function fcms_gl_mapping_guard() returns trigger language plpgsql as $$
declare d gl_accounts; c gl_accounts; delta integer; has_cash boolean;
begin
 if TG_OP='DELETE' then raise exception 'Posting mappings are retained as accounting evidence' using errcode='23514'; end if;
 if TG_OP='INSERT' then
  if new.state<>'PENDING' or new.version<>0 then raise exception 'Mappings start pending independent review' using errcode='23514'; end if;
 else
  if row(new.transaction_id,new.source_event,new.debit_account_id,new.credit_account_id,new.voucher_kind,new.cash_flow,new.policy_reference,new.maker_id,new.request_key,new.payload_hash,new.created_at)
   is distinct from row(old.transaction_id,old.source_event,old.debit_account_id,old.credit_account_id,old.voucher_kind,old.cash_flow,old.policy_reference,old.maker_id,old.request_key,old.payload_hash,old.created_at)
  then raise exception 'Mapping revisions are immutable' using errcode='23514'; end if;
  if new.version<>old.version+1 then raise exception 'Mapping version must advance once' using errcode='23514'; end if;
  if old.state='PENDING' then
   if new.state not in ('APPROVED','REJECTED','CANCELLED') or (new.state='CANCELLED' and new.checker_id<>new.maker_id)
   then raise exception 'Invalid mapping review transition' using errcode='23514'; end if;
  elsif old.state='APPROVED' then
   if new.state<>'RETIRED' or row(new.checker_id,new.review_reason,new.reviewed_at) is distinct from row(old.checker_id,old.review_reason,old.reviewed_at)
   then raise exception 'An approved mapping can only be retired with its evidence retained' using errcode='23514'; end if;
  else raise exception 'Reviewed mapping history is immutable' using errcode='23514';
  end if;
 end if;
 if TG_OP='INSERT' or new.state='APPROVED' then
  -- Consistent account lock order matches voucher posting.
  perform id from gl_accounts where id in (new.debit_account_id,new.credit_account_id) order by id for share;
  select * into d from gl_accounts where id=new.debit_account_id;
  select * into c from gl_accounts where id=new.credit_account_id;
  if new.voucher_kind='RECEIPT' and d.code='111000' then d.depth:=4; d.cash_account:=true; end if;
  if new.voucher_kind='PAYMENT' and c.code='111000' then c.depth:=4; c.cash_account:=true; end if;
  if d.id is null or c.id is null or not d.active or not c.active or d.depth<>4 or c.depth<>4
  then raise exception 'Active posting accounts are required' using errcode='23514'; end if;
  delta := (case when d.cash_account then 1 else 0 end)-(case when c.cash_account then 1 else 0 end);
  has_cash := d.cash_account or c.cash_account;
  if (new.voucher_kind='RECEIPT' and delta<=0) or (new.voucher_kind='PAYMENT' and delta>=0)
  then raise exception 'Voucher cash direction does not match the accounts' using errcode='23514'; end if;
  if (delta<>0 and new.cash_flow not in ('OPERATING','INVESTING','FINANCING')) or
   (delta=0 and new.cash_flow<>case when has_cash then 'INTERNAL' else 'NONE' end)
  then raise exception 'Cash-flow classification must match the account pair' using errcode='23514'; end if;
 end if;
 return new;
end; $$;
create or replace function fcms_gl_rules_assert() returns trigger language plpgsql as $$
declare mapping_key bigint;m gl_posting_mappings;rule_count integer;
begin
 mapping_key:=case when TG_TABLE_NAME='gl_mapping_rules' then (to_jsonb(new)->>'mapping_id')::bigint else (to_jsonb(new)->>'id')::bigint end;
 select * into m from gl_posting_mappings where id=mapping_key;
 select count(*) into rule_count from gl_mapping_rules where mapping_id=mapping_key;
 if rule_count not between 1 and 5 or
 (rule_count>1 and exists(select 1 from gl_mapping_rules where mapping_id=mapping_key and component='TOTAL')) or
 (m.source_event<>'MANUAL_JOURNAL' and (rule_count<>1 or not exists(select 1 from gl_mapping_rules where mapping_id=mapping_key and component='TOTAL'))) or
 not exists(select 1 from gl_mapping_rules where mapping_id=mapping_key and debit_account_id=m.debit_account_id and credit_account_id=m.credit_account_id)
 then raise exception 'Invalid component template' using errcode='23514';end if;
 if m.state in ('PENDING','APPROVED') and exists(select 1 from gl_mapping_rules r join gl_accounts d on d.id=r.debit_account_id join gl_accounts c on c.id=r.credit_account_id
 where r.mapping_id=mapping_key and (not d.active or not c.active or (d.depth<>4 and not (m.voucher_kind='RECEIPT' and d.code='111000')) or (c.depth<>4 and not (m.voucher_kind='PAYMENT' and c.code='111000')) or
 (m.voucher_kind='RECEIPT' and (not (d.cash_account or d.code='111000') or (c.cash_account or c.code='111000'))) or
 (m.voucher_kind='PAYMENT' and ((d.cash_account or d.code='111000') or not (c.cash_account or c.code='111000'))) or
 ((d.cash_account or d.code='111000')<>(c.cash_account or c.code='111000') and m.cash_flow not in ('OPERATING','INVESTING','FINANCING')) or
 ((d.cash_account or d.code='111000')=(c.cash_account or c.code='111000') and m.cash_flow<>case when (d.cash_account or d.code='111000') then 'INTERNAL' else 'NONE' end)))
 then raise exception 'Invalid component accounts or cash flow' using errcode='23514';end if;
 return new;
end; $$;
-- A configured transaction may own its activity without a voucher-wide default.
create or replace function fcms_gl_voucher_assert() returns trigger language plpgsql as $$
declare v gl_vouchers;j gl_journals;journal_key bigint;cnt integer;
begin
 journal_key:=coalesce((to_jsonb(new)->>'journal_id')::bigint,(to_jsonb(new)->>'id')::bigint);
 select * into v from gl_vouchers where journal_id=journal_key;
 if v.journal_id is null then return new;end if;
 select * into j from gl_journals where id=journal_key;
 select count(*) into cnt from gl_voucher_postings where journal_id=journal_key;
 if v.reference<>j.reference or not exists(select 1 from gl_voucher_number_reservations n where n.number=v.number and n.journal_id=j.id and n.actor_id=j.maker_id and n.request_key=j.request_key and n.effective_date=j.effective_date and n.kind=j.kind)
 or v.row_count<>(select count(*) from gl_voucher_rows where journal_id=journal_key) or v.total<>(select sum(amount) from gl_voucher_rows where journal_id=journal_key)
 or cnt not between 2 and 500 or cnt<>(select count(*) from gl_lines where journal_id=journal_key)
 or exists(select 1 from gl_voucher_rows r left join gl_voucher_postings e on e.journal_id=r.journal_id and e.ordinal=r.ordinal where r.journal_id=journal_key group by r.ordinal,r.amount
 having count(e.entry_no) not between 2 and 50 or count(distinct e.entry_no)<>max(e.entry_no) or coalesce(sum(e.amount) filter(where e.side='DEBIT'),0)<>r.amount or coalesce(sum(e.amount) filter(where e.side='CREDIT'),0)<>r.amount)
 or exists(select 1 from gl_voucher_postings d join gl_voucher_postings c using(journal_id,ordinal,account_id) where d.journal_id=journal_key and d.side='DEBIT' and c.side='CREDIT')
 or exists((select line_number,account_id,case when side='DEBIT' then amount else 0 end,case when side='CREDIT' then amount else 0 end from gl_voucher_postings where journal_id=journal_key)
 except all(select line_number,account_id,debit,credit from gl_lines where journal_id=journal_key))
 or exists((select line_number,account_id,debit,credit from gl_lines where journal_id=journal_key)
 except all(select line_number,account_id,case when side='DEBIT' then amount else 0 end,case when side='CREDIT' then amount else 0 end from gl_voucher_postings where journal_id=journal_key))
 or exists(select 1 from gl_voucher_rows r where r.journal_id=journal_key and (
 (r.activity_id is not null and r.mapping_id is null) or
 (r.mapping_id is not null and exists(select 1 from gl_voucher_equity e where e.journal_id=r.journal_id)) or
 (r.debit_account_id is null and (r.mapping_id is not null or r.component<>'TOTAL')) or
 (r.debit_account_id is not null and ((select count(*) from gl_voucher_postings e where e.journal_id=r.journal_id and e.ordinal=r.ordinal)<>2 or
 not exists(select 1 from gl_voucher_postings e where e.journal_id=r.journal_id and e.ordinal=r.ordinal and e.side='DEBIT' and e.account_id=r.debit_account_id and e.amount=r.amount) or
 not exists(select 1 from gl_voucher_postings e where e.journal_id=r.journal_id and e.ordinal=r.ordinal and e.side='CREDIT' and e.account_id=r.credit_account_id and e.amount=r.amount))) or
 (r.mapping_id is not null and not exists(select 1 from gl_posting_mappings m join gl_mapping_rules rule on rule.mapping_id=m.id join gl_transactions t on t.id=m.transaction_id
 where m.id=r.mapping_id and m.voucher_kind=j.kind and t.activity_id=coalesce(r.activity_id,v.activity_id) and rule.component=r.component and fcms_template_matches(rule.debit_account_id,r.debit_account_id,j.kind='RECEIPT')
 and fcms_template_matches(rule.credit_account_id,r.credit_account_id,j.kind='PAYMENT')))))
 then raise exception 'Voucher envelope must match its complete balanced journal' using errcode='23514';end if;
 if j.kind in ('RECEIPT','PAYMENT') then
  if not exists(select 1 from gl_voucher_postings where journal_id=journal_key and account_id=v.money_account_id and side=case j.kind when 'RECEIPT' then 'DEBIT' else 'CREDIT' end)
  or exists(select 1 from gl_voucher_postings e join gl_accounts a on a.id=e.account_id where e.journal_id=journal_key and a.cash_account<>(e.side=case j.kind when 'RECEIPT' then 'DEBIT' else 'CREDIT' end))
  or exists((select distinct e.account_id,v.reference from gl_voucher_postings e where e.journal_id=journal_key and e.side=case j.kind when 'RECEIPT' then 'DEBIT' else 'CREDIT' end) except(select account_id,reference from gl_voucher_money_references where journal_id=journal_key))
  or exists((select account_id,reference from gl_voucher_money_references where journal_id=journal_key) except(select distinct e.account_id,v.reference from gl_voucher_postings e where e.journal_id=journal_key and e.side=case j.kind when 'RECEIPT' then 'DEBIT' else 'CREDIT' end))
  then raise exception 'Voucher money accounts and references must match' using errcode='23514';end if;
 elsif v.money_account_id is not null or exists(select 1 from gl_voucher_money_references where journal_id=journal_key) then raise exception 'Journal has no money reference reservation' using errcode='23514';end if;
 return new;
end; $$;


-- Preserve past documents as evidence only. Empty installations retain no billing tables.
alter table fcms_catalog_fields drop constraint fcms_catalog_fields_scope_check,
 add check(scope in ('CLIENT','AGREEMENT','ENTRY','SERVICE')),
 add column account_id bigint references gl_accounts(id),
 add column position_no integer,
 add check((scope='SERVICE')=(account_id is not null)),
 add check(scope<>'SERVICE' or (position_no between 0 and 31 and data_type='DECIMAL'));
create unique index fcms_service_account on fcms_catalog_fields(catalog_id,account_id)
 where retired is null and account_id is not null;
alter table gl_service_voucher_rows drop constraint gl_service_voucher_rows_check,
 add column income_field_id bigint references fcms_catalog_fields(id),
 add check(financial_year_id is null or operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT'));
create index gl_client_service_control on gl_service_voucher_rows(client_key,receivable_account_id,activity_id)
 where receivable_account_id is not null;
alter table fcms_catalog drop constraint fcms_catalog_check,
 add check((kind='TYPE')=(slug is not null) and (kind='TYPE')=(prefix is not null));

create table fcms_billing_archive (
 source text not null, source_id bigint not null, evidence jsonb not null, primary key(source,source_id)
);
insert into fcms_billing_archive select 'agreement',id,to_jsonb(a) from fcms_service_agreements a;
insert into fcms_billing_archive select 'entry',id,to_jsonb(e) from fcms_service_entries e;
insert into fcms_billing_archive select 'service',id,jsonb_build_object('basis',basis,'default_fee',default_fee)
 from fcms_catalog where kind='SERVICE';
insert into fcms_billing_archive select 'command',row_number() over(),to_jsonb(c) from fcms_service_field_commands c;
create trigger billing_archive_immutable before update or delete on fcms_billing_archive
 for each row execute function fcms_gl_evidence_guard();
alter table fcms_catalog drop column basis, drop column default_fee;
alter table gl_service_voucher_rows drop constraint gl_service_voucher_rows_service_entry_id_fkey;
create or replace view fcms_service_movements as
 select s.client_key,coalesce((e.evidence->>'service_id')::bigint,sa.service_id) service_id,s.activity_id,s.service_entry_id,
 s.financial_year_id,s.operation,s.ordinal,j.id journal_id,v.journal_id source_id,j.effective_date,
 v.amount * movement.direction amount,v.debit_account_id,v.credit_account_id,s.financial_field_id
 from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
 left join fcms_billing_archive e on e.source='entry' and e.source_id=s.service_entry_id
 left join fcms_service_activities sa on sa.activity_id=s.activity_id
 cross join lateral (select s.journal_id,1 union all
    select r.id,-1 from gl_journals r where r.reverses_id=s.journal_id and r.state='POSTED') movement(id,direction)
 join gl_journals j on j.id=movement.id and j.state='POSTED';

create or replace view gl_service_fee_movements as
 select activity_id,client_key,financial_year_id,
 case when operation='CHARGE' then debit_account_id else credit_account_id end receivable_account_id,
 journal_id,effective_date,case when operation='CHARGE' then amount else 0 end expected,
 case when operation in ('SETTLEMENT','APPLY_CREDIT') then amount else 0 end received, service_entry_id,financial_field_id
 from fcms_service_movements where operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT');

drop table fcms_service_entries,fcms_service_agreements,fcms_service_field_commands;

-- Convert historical configured accounts without guessing missing account mappings.
with prior as (
 select catalog_id,unnest(array[debit_account_id,credit_account_id]) account_id
 from fcms_catalog_fields where retired is null and posting_role in ('FEE','COST')
 union select service_id,receivable_account_id from fcms_service_activities join gl_activities on activity_id=id
), numbered as (
 select catalog_id,a.id,left(a.code||' '||a.name,100) label,
 row_number() over(partition by catalog_id order by a.id)-1 pos
 from prior p join gl_accounts a on a.id=p.account_id where a.active
)
insert into fcms_catalog_fields(catalog_id,scope,name_en,name_sw,data_type,required,introduced,account_id,position_no)
 select catalog_id,'SERVICE',label,label,'DECIMAL',true,1,id,pos from numbered;
create or replace function fcms_service_voucher_capture_guard() returns trigger language plpgsql as $$
declare captured record;
begin
    select j.state,j.kind,v.client_key,r.activity_id,r.debit_account_id,r.credit_account_id,r.amount,
           a.client_mode,a.receivable_account_id as configured_receivable
        into captured
        from gl_voucher_rows r join gl_vouchers v using(journal_id)
        join gl_journals j on j.id=v.journal_id join gl_activities a on a.id=r.activity_id
        where r.journal_id=new.journal_id and r.ordinal=new.ordinal;

    if new.service_entry_id is not null or captured.state is distinct from 'DRAFT'
       or captured.activity_id is distinct from new.activity_id or captured.client_key is distinct from new.client_key
    then raise exception 'Invalid service capture' using errcode='23514'; end if;
    if exists(select 1 from fcms_service_activities where activity_id=new.activity_id) then
        if not exists(
          select 1 from fcms_service_activities sa join fcms_catalog s on s.id=sa.service_id
          join fcms_catalog_fields f on f.catalog_id=s.id and f.id=new.financial_field_id
          join gl_accounts a on a.id=f.account_id
          left join fcms_catalog_fields i on i.catalog_id=s.id and i.id=new.income_field_id and i.retired is null
          left join gl_accounts inc on inc.id=i.account_id and inc.classification='INCOME' and inc.active
          where sa.activity_id=new.activity_id and f.retired is null and a.active and not a.cash_account
          and exists(select 1 from client_profile_directory p where p.client_key=new.client_key)
          and (new.operation in ('SETTLEMENT','APPLY_CREDIT') or (s.active and exists(
           select 1 from fcms_service_types st join fcms_catalog t on t.id=st.type_id
           where st.service_id=s.id and t.active and t.slug=split_part(new.client_key,':',1))))
          and (new.operation='CHARGE')=(new.income_field_id is not null)
          and ((new.operation='COST' and captured.kind='PAYMENT' and a.classification='EXPENSE'
                and a.id=captured.debit_account_id and fcms_cash_choice(captured.credit_account_id))
           or (a.classification='ASSET' and a.id=new.receivable_account_id and (
            (new.operation='CHARGE' and captured.kind='JOURNAL' and a.id=captured.debit_account_id and inc.id=captured.credit_account_id)
            or (a.id=captured.credit_account_id and (
             (new.operation='SETTLEMENT' and captured.kind='RECEIPT' and fcms_cash_choice(captured.debit_account_id))
             or (new.operation='APPLY_CREDIT' and captured.kind='JOURNAL' and exists(
               select 1 from gl_accounts where id=captured.debit_account_id and classification='LIABILITY'))))))))
        then raise exception 'Service accounts must match this client and activity' using errcode='23514'; end if;
        return new;
    end if;
    if new.financial_field_id is not null or new.income_field_id is not null
       or ((new.operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT'))<>(new.financial_year_id is not null))
    then raise exception 'Invalid ordinary service evidence' using errcode='23514'; end if;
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
    if new.operation not in ('SMS_IN','SMS_OUT') and not exists (
        select 1 from client_profile_directory d where d.client_key=new.client_key
          and (new.operation in ('SETTLEMENT','APPLY_CREDIT') or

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
        select 1 from gl_lines l join (
            select receivable_account_id as id from gl_activities where receivable_account_id is not null
            union select debit_account_id from fcms_catalog_fields where posting_role='FEE'
            union select f.account_id from fcms_catalog_fields f join gl_accounts a on a.id=f.account_id where a.classification='ASSET'
        ) controls on controls.id=l.account_id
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


    if exists(select 1 from gl_voucher_rows v join fcms_service_activities sa on sa.activity_id=v.activity_id
       left join gl_service_voucher_rows s using(journal_id,ordinal)
       where v.journal_id=source_id and s.journal_id is null)
    then raise exception 'Missing client subledger evidence' using errcode='23514'; end if;
    for fee in
      select sa.service_id,s.client_key,s.receivable_account_id,
          sum(case when s.operation='CHARGE' then v.amount else -v.amount end)*direction delta
      from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
      join fcms_service_activities sa on sa.activity_id=s.activity_id
      where s.journal_id=source_id and s.receivable_account_id is not null
      group by 1,2,3 order by 1,2,3
    loop
      perform pg_advisory_xact_lock(hashtextextended('service/'||fee.service_id||'/'||fee.client_key||'/'||fee.receivable_account_id,0));
      select coalesce(sum(case when m.operation='CHARGE' then m.amount else -m.amount end),0),max(m.effective_date)
      into expected,last_date from fcms_service_movements m
      where m.service_id=fee.service_id and m.client_key=fee.client_key and m.operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT')
        and (case when m.operation='CHARGE' then m.debit_account_id else m.credit_account_id end)=fee.receivable_account_id;
      if new.effective_date<last_date or expected+fee.delta<0
      then raise exception 'Fee journal conflicts with the posted receivable' using errcode='23514'; end if;
    end loop;
    for fee in
        select s.service_entry_id,s.financial_field_id,
               case when s.financial_field_id is null then s.activity_id else 0 end activity_id,
               s.financial_year_id,s.client_key,
               sum(case when s.operation='CHARGE' then v.amount else 0 end)*direction as charge,
               sum(case when s.operation in ('SETTLEMENT','APPLY_CREDIT') then v.amount else 0 end)*direction as settlement,
               count(*) filter (where s.operation='CHARGE') as charge_count
        from gl_service_voucher_rows s join gl_voucher_rows v using(journal_id,ordinal)
        where s.journal_id=source_id and not exists(select 1 from fcms_service_activities where activity_id=s.activity_id) and s.operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT')
        group by 1,2,3,4,5
        order by 3,4,5,1,2
    loop
        perform pg_advisory_xact_lock(hashtextextended(
            'FCMS_SERVICE_FEE/'||fee.activity_id||'/'||fee.financial_year_id||'/'||fee.client_key||'/'||coalesce(fee.financial_field_id,0),0));
        select coalesce(sum(m.expected),0),coalesce(sum(m.received),0),max(m.effective_date)
          into expected,received,last_date from gl_service_fee_movements m
          where (fee.financial_field_id is not null or m.activity_id=fee.activity_id) and m.financial_year_id=fee.financial_year_id
              and m.client_key=fee.client_key and m.service_entry_id is not distinct from fee.service_entry_id
              and m.financial_field_id is not distinct from fee.financial_field_id;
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

