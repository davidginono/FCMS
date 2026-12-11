-- Client-owned historical snapshots are register evidence, never inferred GL receipts.
set local lock_timeout='10s';
lock table saccos,amcos,unions,microfinance_clients in share row exclusive mode;
alter table gl_vouchers alter column party type varchar(255);
create table client_finance_balances (
 category varchar(20) not null check(category in ('saccos','amcos','unions','microfinance')),
 client_id bigint not null,field varchar(20) not null,
 opening_amount numeric(14,2) not null,current_amount numeric(14,2) not null,
 opening_paid_date date,
 captured_at timestamptz not null default current_timestamp,
 primary key(category,client_id,field)
);
create table client_finance_applications (
 operation_id bigint primary key,category varchar(20) not null,client_id bigint not null,
 applied_at timestamptz not null default current_timestamp
);
create table client_finance_application_lines (
 operation_id bigint not null references client_finance_applications(operation_id),field varchar(20) not null,
 amount numeric(14,2) not null check(amount<>0),primary key(operation_id,field)
);
create index client_finance_applications_owner on client_finance_applications(category,client_id,operation_id);
create trigger client_finance_application_lines_retained before update or delete on client_finance_application_lines for each row execute function fcms_gl_evidence_guard();
create trigger client_finance_applications_retained before update or delete on client_finance_applications for each row execute function fcms_gl_evidence_guard();
create function fcms_client_money_fields(category text) returns jsonb language sql immutable as $$
 select jsonb_object_agg(k,v) from (values
 ('ANNUAL','annual_fee'),('CASH','amount'),('WHT','withholding_tax'),('INSTALL','system_install_fee'),
 ('TRAINING','training_fee'),('MOBILE','android_fee'),('REINSTALL','system_reinstall_fee'),('SMS','bulk_sms_fee'),
 ('HOSTING','hosting_fee'),('ESS','ess_fee'),('BACKUP','cloud_backup_fee'),('PROGRAMMER','programmer_cost'),
 ('COMMISSION','commission'),('MOBILE_COST','android_cost'),('BACKUP_COST','cloud_backup_cost')) f(k,v)
 where case when k in ('WHT','COMMISSION') then category in ('saccos','unions')
 when k in ('SMS','HOSTING') then category<>'microfinance'
 when k in ('ESS','BACKUP','MOBILE_COST','BACKUP_COST') then category='saccos' else true end;
$$;
do $$ declare category text;table_name text;begin
 foreach category in array array['saccos','amcos','unions','microfinance'] loop
  table_name:=case when category='microfinance' then 'microfinance_clients' else category end;
  execute format('insert into client_finance_balances(category,client_id,field,opening_amount,current_amount,opening_paid_date)
   select %L,c.id,f.key,coalesce((to_jsonb(c)->>f.value)::numeric,0),coalesce((to_jsonb(c)->>f.value)::numeric,0),case when f.key=''CASH'' then (to_jsonb(c)->>''date_paid'')::date end
   from %I c cross join jsonb_each_text(fcms_client_money_fields(%L)) f',category,table_name,category);
  execute format('insert into client_finance_balances(category,client_id,field,opening_amount,current_amount) select %L,id,''CREDIT'',0,0 from %I',category,table_name);
 end loop;
end; $$;
create function fcms_client_money_guard() returns trigger language plpgsql as $$
declare category text:=TG_ARGV[0];f record;before_values jsonb;after_values jsonb:=to_jsonb(new);
begin
 if TG_OP='INSERT' and not (category='saccos' and coalesce(current_setting('fcms.client_finance_import',true),'')='on') then
  for f in select * from jsonb_each_text(fcms_client_money_fields(category)) loop
   if f.key<>'ANNUAL' and coalesce((after_values->>f.value)::numeric,0)<>0 then
    raise exception 'Use a client financial transaction' using errcode='23514';end if;
  end loop;
  if category='saccos' and after_values->>'date_paid' is not null then raise exception 'Use a dated client receipt' using errcode='23514';end if;
 elsif TG_OP='UPDATE' and current_setting('fcms.client_finance_write',true) is distinct from 'on' then
  before_values:=to_jsonb(old);
  for f in select * from jsonb_each_text(fcms_client_money_fields(category)) loop
   if after_values->f.value is distinct from before_values->f.value then raise exception 'Client money is transaction-derived' using errcode='23514';end if;
  end loop;
  if new.financial_year_id is distinct from old.financial_year_id then raise exception 'Client financial year is retained' using errcode='23514';end if;
  if category='saccos' and after_values->'date_paid' is distinct from before_values->'date_paid' then raise exception 'Payment dates are transaction-derived' using errcode='23514';end if;
 end if;
 return new;
end; $$;
create function fcms_client_money_capture() returns trigger language plpgsql as $$
begin
 insert into client_finance_balances(category,client_id,field,opening_amount,current_amount,opening_paid_date)
 select TG_ARGV[0],new.id,f.key,coalesce((to_jsonb(new)->>f.value)::numeric,0),coalesce((to_jsonb(new)->>f.value)::numeric,0),case when f.key='CASH' then (to_jsonb(new)->>'date_paid')::date end
 from jsonb_each_text(fcms_client_money_fields(TG_ARGV[0])) f;
 insert into client_finance_balances(category,client_id,field,opening_amount,current_amount) values(TG_ARGV[0],new.id,'CREDIT',0,0);
 return new;
end; $$;
do $$ declare category text;table_name text;begin
 foreach category in array array['saccos','amcos','unions','microfinance'] loop
  table_name:=case when category='microfinance' then 'microfinance_clients' else category end;
  execute format('create trigger client_money_guard before insert or update on %I for each row execute function fcms_client_money_guard(%L)',table_name,category);
  execute format('create trigger client_money_capture after insert on %I for each row execute function fcms_client_money_capture(%L)',table_name,category);
 end loop;
end; $$;
create function fcms_client_balance_guard() returns trigger language plpgsql as $$
begin
 if TG_OP='DELETE' or row(new.category,new.client_id,new.field,new.opening_amount,new.opening_paid_date,new.captured_at) is distinct from row(old.category,old.client_id,old.field,old.opening_amount,old.opening_paid_date,old.captured_at)
 or current_setting('fcms.client_finance_write',true) is distinct from 'on'
 then raise exception 'Opening snapshots are retained; balances require financial commands' using errcode='23514';end if;
 return new;
end; $$;
create trigger client_balance_guard before update or delete on client_finance_balances for each row execute function fcms_client_balance_guard();

-- Immutable policy versions: direct posting is a narrowly scoped, explicit client-finance policy.
create table gl_client_finance_policies (
 id bigint generated always as identity primary key,review_receipts boolean not null,review_expenses boolean not null,
 actor_id bigint references users(id),reason varchar(500) not null,created_at timestamptz not null default current_timestamp
);
insert into gl_client_finance_policies(review_receipts,review_expenses,reason) values(true,true,'Initial independent review policy');
create trigger client_finance_policy_retained before update or delete on gl_client_finance_policies for each row execute function fcms_gl_evidence_guard();
create table gl_client_finance_mappings (
 id bigint generated always as identity primary key,category varchar(20) not null,field varchar(20) not null,
 transaction_id bigint not null references gl_transactions(id),maker_id bigint not null references users(id),
 checker_id bigint references users(id),state varchar(10) not null default 'PENDING' check(state in ('PENDING','APPROVED','REJECTED','RETIRED')),
 reason varchar(500) not null,review_reason varchar(500) not null default '',version bigint not null default 0,
 created_at timestamptz not null default current_timestamp,reviewed_at timestamptz,
 check(checker_id is null or checker_id<>maker_id),
 check(state='PENDING' or (checker_id is not null and length(trim(review_reason))>0 and reviewed_at is not null))
);
create unique index client_finance_mapping_current on gl_client_finance_mappings(category,field) where state='APPROVED';
create unique index client_finance_mapping_pending on gl_client_finance_mappings(category,field) where state='PENDING';
create index client_finance_mapping_history on gl_client_finance_mappings(category,field,id desc);
create function fcms_client_mapping_guard() returns trigger language plpgsql as $$
begin
 if TG_OP='DELETE' or row(new.category,new.field,new.transaction_id,new.maker_id,new.reason,new.created_at) is distinct from row(old.category,old.field,old.transaction_id,old.maker_id,old.reason,old.created_at)
 or not ((old.state='PENDING' and new.state in ('APPROVED','REJECTED')) or (old.state='APPROVED' and new.state='RETIRED'))
 then raise exception 'Client mapping evidence is immutable' using errcode='23514';end if;return new;
end; $$;
create trigger client_mapping_guard before update or delete on gl_client_finance_mappings for each row execute function fcms_client_mapping_guard();

create table gl_client_finance_operations (
 id bigint generated always as identity primary key,category varchar(20) not null check(category in ('saccos','amcos','unions','microfinance')),
 client_id bigint not null,client_name varchar(255) not null,financial_year_id bigint references financial_year(id),
 kind varchar(20) not null check(kind in ('RECEIPT','EXPENSE','APPLY','REFUND','REVERSAL','FEE','BASELINE','RECONCILE','CORRECTION','RECLASS','TRANSFER','TRANSFER_IN')),
 capture_kind varchar(20) not null,
 state varchar(12) not null default 'SUBMITTED' check(state in ('SUBMITTED','POSTED','REJECTED','CANCELLED')),
 effective_date date not null,reference varchar(100) not null,evidence varchar(200) not null,reason varchar(500) not null,
 maker_id bigint not null references users(id),checker_id bigint references users(id),review_reason varchar(500) not null default '',
 policy_id bigint not null references gl_client_finance_policies(id),review_required boolean not null,
 request_key uuid not null unique,payload_hash varchar(64) not null,
 corrects_id bigint references gl_client_finance_operations(id),coverage varchar(20) not null default 'UNVERIFIED'
 check(coverage in ('UNVERIFIED','POSTED','OPENING_COVERED','REGISTER_ONLY')),
 coverage_journal_id bigint references gl_journals(id),version bigint not null default 0,balance_version bigint not null,
 cash_movement numeric(16,2) not null default 0,wht_movement numeric(14,2) not null default 0,
 target_client_id bigint,transfer_parent_id bigint unique references gl_client_finance_operations(id),
 created_at timestamptz not null default current_timestamp,posted_at timestamptz,
 check(checker_id is null or checker_id<>maker_id),
 check(corrects_id is null or corrects_id<id),
 check((kind='TRANSFER')=(target_client_id is not null)),check(target_client_id is null or target_client_id<>client_id),
 check((kind='TRANSFER_IN')=(transfer_parent_id is not null)),check(transfer_parent_id is null or transfer_parent_id<id),
 check(state<>'POSTED' or (posted_at is not null and ((review_required and checker_id is not null and length(trim(review_reason))>0) or (not review_required and checker_id is null)))),
 saccos_id bigint generated always as (case when category='saccos' then client_id end) stored references saccos(id),
 amcos_id bigint generated always as (case when category='amcos' then client_id end) stored references amcos(id),
 union_id bigint generated always as (case when category='unions' then client_id end) stored references unions(id),
 microfinance_id bigint generated always as (case when category='microfinance' then client_id end) stored references microfinance_clients(id)
);
create index client_finance_history on gl_client_finance_operations(category,client_id,id desc);
create index client_finance_opening_reviews on gl_client_finance_operations(category,client_id,id desc) where kind in ('BASELINE','RECONCILE') and state='POSTED';
create index client_finance_pending on gl_client_finance_operations(id) where state='SUBMITTED';
create unique index client_finance_receipt_reference on gl_client_finance_operations(category,client_id,reference) where capture_kind='RECEIPT' and state in ('SUBMITTED','POSTED');
create unique index client_finance_correction_once on gl_client_finance_operations(corrects_id) where corrects_id is not null and state in ('SUBMITTED','POSTED');
create index client_finance_saccos_reference on gl_client_finance_operations(saccos_id) where saccos_id is not null;
create index client_finance_amcos_reference on gl_client_finance_operations(amcos_id) where amcos_id is not null;
create index client_finance_union_reference on gl_client_finance_operations(union_id) where union_id is not null;
create index client_finance_microfinance_reference on gl_client_finance_operations(microfinance_id) where microfinance_id is not null;
alter table client_finance_applications add constraint client_finance_application_source foreign key(operation_id) references gl_client_finance_operations(id);
create table gl_client_finance_lines (
 operation_id bigint not null references gl_client_finance_operations(id),field varchar(20) not null,
 amount numeric(14,2) not null check(amount<>0),mapping_id bigint references gl_client_finance_mappings(id),template_id bigint references gl_posting_mappings(id),
 primary key(operation_id,field)
);
create table gl_client_finance_journals (
 operation_id bigint not null references gl_client_finance_operations(id),journal_id bigint not null unique references gl_journals(id),
 primary key(operation_id,journal_id)
);
create table gl_client_finance_allocations (
 operation_id bigint not null references gl_client_finance_operations(id),field varchar(20) not null,
 amount numeric(14,2) not null check(amount>0),primary key(operation_id,field)
);
create trigger client_finance_allocations_retained before update or delete on gl_client_finance_allocations for each row execute function fcms_gl_evidence_guard();
create trigger client_finance_lines_retained before update or delete on gl_client_finance_lines for each row execute function fcms_gl_evidence_guard();
create trigger client_finance_journals_retained before update or delete on gl_client_finance_journals for each row execute function fcms_gl_evidence_guard();
create function fcms_client_operation_guard() returns trigger language plpgsql as $$
begin
 if TG_OP='DELETE' or old.state<>'SUBMITTED' or new.state not in ('POSTED','REJECTED','CANCELLED')
 or (to_jsonb(new)-array['state','checker_id','review_reason','version','posted_at','saccos_id','amcos_id','union_id','microfinance_id']) is distinct from (to_jsonb(old)-array['state','checker_id','review_reason','version','posted_at','saccos_id','amcos_id','union_id','microfinance_id'])
 or new.version<>old.version+1
 then raise exception 'Client financial evidence is immutable' using errcode='23514';end if;
 return new;
end; $$;

-- A rejected reversal attempt remains history and must not reserve the original
-- forever. A replacement attempt may be submitted, with only one live reversal.
alter table gl_journals drop constraint gl_journals_reverses_id_key;
create unique index gl_one_live_reversal on gl_journals(reverses_id) where reverses_id is not null and state not in ('REJECTED','CANCELLED');

-- Only the owning client command may withdraw an entire submitted group.
do $$ declare definition text;begin
 select pg_get_functiondef('fcms_gl_journal_guard()'::regprocedure) into definition;
 definition:=replace(definition,
 'if old.state=''SUBMITTED'' and new.state not in (''REJECTED'',''POSTED'') then',
 'if old.state=''SUBMITTED'' and new.state not in (''REJECTED'',''POSTED'') and not (new.state=''CANCELLED'' and exists(select 1 from gl_client_finance_journals x join gl_client_finance_operations o on o.id=x.operation_id where x.journal_id=new.id and o.id::text=current_setting(''fcms.client_finance_operation'',true) and o.maker_id=new.maker_id and new.checker_id is null)) then');
 execute definition;
end; $$;
create trigger client_operation_guard before update or delete on gl_client_finance_operations for each row execute function fcms_client_operation_guard();

alter table gl_journals add column client_direct_policy_id bigint references gl_client_finance_policies(id);
do $$ declare c record;begin
 for c in select conname from pg_constraint where conrelid='gl_journals'::regclass and contype='c'
 and pg_get_constraintdef(oid) like '%state%POSTED%checker_id%posted_at%' loop
  execute format('alter table gl_journals drop constraint %I',c.conname);
 end loop;
end; $$;
alter table gl_journals add constraint journal_posting_authority check(state<>'POSTED' or
 (posted_at is not null and length(trim(review_comment))>0 and
 ((checker_id is not null and client_direct_policy_id is null) or (checker_id is null and client_direct_policy_id is not null))));

-- Deferred group checks prevent posting a cash leg without WHT, applying a balance twice,
-- or bypassing the client review path through ordinary journal URLs.
create function fcms_client_finance_assert() returns trigger language plpgsql as $$
declare op_id bigint;o gl_client_finance_operations;member record;
begin
 if TG_TABLE_NAME='gl_client_finance_operations' then op_id:=new.id;
 elsif TG_TABLE_NAME='gl_client_finance_journals' then op_id:=new.operation_id;
 else select operation_id into op_id from gl_client_finance_journals where journal_id=new.id;
 end if;
 if op_id is null then
  if TG_TABLE_NAME='gl_journals' and (new.client_direct_policy_id is not null or exists(select 1 from gl_client_finance_journals where journal_id=new.reverses_id))
  then raise exception 'Client commands own their complete journal group' using errcode='23514';end if;
  return new;
 end if;
 select * into o from gl_client_finance_operations where id=op_id;
 for member in select j.* from gl_client_finance_journals x join gl_journals j on j.id=x.journal_id where x.operation_id=op_id loop
  if member.state<>(case o.state when 'CANCELLED' then 'CANCELLED' else o.state end)
  or (o.state='POSTED' and (member.checker_id is distinct from o.checker_id or
   (not o.review_required and (o.kind not in ('RECEIPT','EXPENSE') or o.corrects_id is not null or member.client_direct_policy_id is distinct from o.policy_id))))
  then raise exception 'Client settlement must transition atomically' using errcode='23514';end if;
 end loop;
 if o.state='POSTED' and not exists(select 1 from client_finance_applications where operation_id=o.id and category=o.category and client_id=o.client_id)
 then raise exception 'Posted client balances must be applied once' using errcode='23514';end if;
 if o.state='POSTED' and (
  exists((select field,amount from gl_client_finance_lines where operation_id=o.id) except all(select field,amount from client_finance_application_lines where operation_id=o.id))
  or exists((select field,amount from client_finance_application_lines where operation_id=o.id) except all(select field,amount from gl_client_finance_lines where operation_id=o.id)))
 then raise exception 'Client register changes must match the complete command' using errcode='23514';end if;
 if o.cash_movement<>(select coalesce(sum(l.debit-l.credit),0) from gl_client_finance_journals x join gl_lines l on l.journal_id=x.journal_id join gl_accounts a on a.id=l.account_id where x.operation_id=o.id and a.cash_account)
 then raise exception 'Client cash evidence must match the complete voucher group' using errcode='23514';end if;
 if (select count(*) from gl_client_finance_journals x join gl_lines l on l.journal_id=x.journal_id where x.operation_id=o.id)>500
 then raise exception 'Client commands retain the 500-entry bound' using errcode='23514';end if;
 if not o.review_required and not exists(select 1 from gl_client_finance_policies p where p.id=o.policy_id and
 ((o.kind='RECEIPT' and not p.review_receipts) or (o.kind='EXPENSE' and not p.review_expenses)))
 then raise exception 'Direct posting requires the captured routine policy' using errcode='23514';end if;
 if o.kind='TRANSFER' and not exists(select 1 from gl_client_finance_operations child join gl_client_finance_lines outgoing on outgoing.operation_id=o.id and outgoing.field='CREDIT' join gl_client_finance_lines incoming on incoming.operation_id=child.id and incoming.field='CREDIT'
  where child.transfer_parent_id=o.id and child.kind='TRANSFER_IN' and child.category=o.category and child.client_id=o.target_client_id and child.state=o.state and child.maker_id=o.maker_id and child.checker_id is not distinct from o.checker_id and incoming.amount=-outgoing.amount and incoming.amount>0)
 then raise exception 'Client credit transfer must settle both clients atomically' using errcode='23514';end if;
 if o.kind='TRANSFER_IN' and not exists(select 1 from gl_client_finance_operations parent where parent.id=o.transfer_parent_id and parent.kind='TRANSFER' and parent.target_client_id=o.client_id and parent.category=o.category and parent.state=o.state)
 then raise exception 'Client credit transfer requires its owning command' using errcode='23514';end if;
 return new;
end; $$;
create constraint trigger client_finance_complete after insert or update on gl_client_finance_operations deferrable initially deferred for each row execute function fcms_client_finance_assert();
create constraint trigger client_finance_journals_complete after insert on gl_client_finance_journals deferrable initially deferred for each row execute function fcms_client_finance_assert();
create constraint trigger client_finance_post_complete after insert or update on gl_journals deferrable initially deferred for each row execute function fcms_client_finance_assert();

create function fcms_client_balance_assert() returns trigger language plpgsql as $$
declare balance client_finance_balances;
begin
 select * into balance from client_finance_balances where category=new.category and client_id=new.client_id and field=new.field;
 if balance.current_amount<>balance.opening_amount+(select coalesce(sum(l.amount),0) from client_finance_application_lines l join client_finance_applications a on a.operation_id=l.operation_id where a.category=balance.category and a.client_id=balance.client_id and l.field=balance.field)
 then raise exception 'Client totals must reconcile to opening and applied transactions' using errcode='23514';end if;
 return new;
end; $$;
create constraint trigger client_balance_complete after update on client_finance_balances deferrable initially deferred for each row execute function fcms_client_balance_assert();

-- Retain the client-credit control account through changes in the shared template
-- workspace as well as changes to the client allocation binding.
create function fcms_client_credit_template_guard() returns trigger language plpgsql as $$
begin
 if new.state='APPROVED' and old.state='PENDING' and exists(
  select 1 from gl_client_finance_mappings b where b.transaction_id=new.transaction_id and b.field='CREDIT' and b.state='APPROVED'
  and (exists(select 1 from client_finance_balances c where c.category=b.category and c.field='CREDIT' and c.current_amount<>0)
   or exists(select 1 from gl_client_finance_operations o join gl_client_finance_lines l on l.operation_id=o.id where o.category=b.category and o.state='SUBMITTED' and l.field='CREDIT'))
  and new.credit_account_id is distinct from (select m.credit_account_id from gl_posting_mappings m where m.transaction_id=new.transaction_id and m.id<>new.id and m.state='RETIRED' order by m.reviewed_at desc,m.id desc limit 1))
 then raise exception 'Outstanding client credit retains its control account' using errcode='23514';end if;
 return new;
end; $$;
create trigger client_credit_template_guard before update on gl_posting_mappings for each row execute function fcms_client_credit_template_guard();

-- A client maker may request a correction to their own capture. The independent
-- checker must still differ from both makers; unrelated reversals are unchanged.
create function fcms_client_correction_owns(original_journal bigint,command_id bigint) returns boolean language sql stable as $$
 with recursive lineage(id,depth) as (
  select corrects_id,1 from gl_client_finance_operations where id=command_id and corrects_id is not null
  union all select p.corrects_id,l.depth+1 from lineage l join gl_client_finance_operations p on p.id=l.id where p.corrects_id is not null and l.depth<100
 ) select exists(select 1 from lineage l join gl_client_finance_journals x on x.operation_id=l.id where x.journal_id=original_journal);
$$;
do $$ declare definition text;begin
 select pg_get_functiondef('fcms_gl_post_guard()'::regprocedure) into definition;
 if position('new.maker_id=o.maker_id or new.checker_id=o.maker_id' in definition)=0 then raise exception 'Unexpected reversal authority guard';end if;
 definition:=replace(definition,'new.maker_id=o.maker_id or new.checker_id=o.maker_id',
 '(new.maker_id=o.maker_id and not exists(select 1 from gl_client_finance_journals x join gl_client_finance_operations c on c.id=x.operation_id where x.journal_id=new.id and fcms_client_correction_owns(o.id,c.id) and c.review_required and c.maker_id=new.maker_id)) or new.checker_id=o.maker_id');
 execute definition;
end; $$;

insert into claims(name) values ('client.finance.write'),('client.finance.review'),('client.finance.policy') on conflict do nothing;
insert into role_claims(role_id,claim) select role_id,'client.finance.write' from role_claims where claim='accounting.write' on conflict do nothing;
insert into role_claims(role_id,claim) select role_id,'client.finance.policy' from role_claims where claim='workspace.admin' on conflict do nothing;

insert into role_claims(role_id,claim) select r.role_id,c.name from role_claims r cross join claims c where r.claim='workspace.director' and c.name in ('accounting.review','client.finance.review') on conflict do nothing;
