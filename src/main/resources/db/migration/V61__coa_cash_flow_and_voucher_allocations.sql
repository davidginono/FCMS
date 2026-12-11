alter table gl_account_reporting add column cash_flow varchar(12) not null default ''
  check(cash_flow in ('','OPERATING','INVESTING','FINANCING'));

create or replace function fcms_gl_reporting_guard() returns trigger language plpgsql as $$
declare a gl_accounts; current_id bigint;
begin
 if TG_OP='DELETE' then raise exception 'Reporting definitions are retained as evidence' using errcode='23514'; end if;
 if TG_OP='INSERT' then
  if new.state<>'PENDING' or new.version<>0 then raise exception 'Reporting definitions start pending independent review' using errcode='23514'; end if;
 else
  if row(new.id,new.account_id,new.account_version,new.base_id,new.section,new.cash_flow,new.note_no,new.note_text,new.reason,new.maker_id,new.request_key,new.payload_hash,new.created_at)
     is distinct from row(old.id,old.account_id,old.account_version,old.base_id,old.section,old.cash_flow,old.note_no,old.note_text,old.reason,old.maker_id,old.request_key,old.payload_hash,old.created_at)
  then raise exception 'Reporting proposal content is immutable' using errcode='23514'; end if;
  if new.version<>old.version+1 then raise exception 'Reporting revision must advance once' using errcode='23514'; end if;
  if old.state='PENDING' then
   if new.state not in ('APPROVED','REJECTED','CANCELLED') then raise exception 'Invalid reporting decision' using errcode='23514'; end if;
  elsif old.state='APPROVED' then
   if new.state<>'RETIRED' or row(new.checker_id,new.reviewed_at,new.review_reason) is distinct from row(old.checker_id,old.reviewed_at,old.review_reason)
   then raise exception 'Approved reporting evidence can only be superseded' using errcode='23514'; end if;
  else raise exception 'Reporting decision history is immutable' using errcode='23514';
  end if;
 end if;
 -- Match the application lock order: account, then its immutable proposal.
 select * into a from gl_accounts where id=new.account_id for update;
 if TG_OP='INSERT' or new.state='APPROVED' then
  if a.id is null or not a.active or a.version<>new.account_version then raise exception 'Active unchanged account is required' using errcode='23514'; end if;
  if new.section<>'' and (a.depth<>2 or a.classification not in ('ASSET','LIABILITY') or
       a.classification='ASSET' and new.section not in ('CURRENT_ASSETS','NON_CURRENT_ASSETS','UNCLASSIFIED') or
       a.classification='LIABILITY' and new.section not in ('CURRENT_LIABILITIES','NON_CURRENT_LIABILITIES','UNCLASSIFIED'))
  then raise exception 'Reporting section requires the matching actual subgroup' using errcode='23514'; end if;
 end if;
 if TG_OP='INSERT' then
  select id into current_id from gl_account_reporting where account_id=new.account_id and state='APPROVED';
  if new.base_id is distinct from current_id then raise exception 'Reporting base changed' using errcode='23514'; end if;
 elsif new.state='APPROVED' then
  if new.base_id is null then
   if exists(select 1 from gl_account_reporting where account_id=new.account_id and state in ('APPROVED','RETIRED'))
   then raise exception 'Reporting base changed' using errcode='23514'; end if;
  elsif not exists(select 1 from gl_account_reporting where id=new.base_id and account_id=new.account_id and state='RETIRED' and replaced_by=new.id and retired_by=new.checker_id and retired_at=new.reviewed_at)
  then raise exception 'Reporting replacement must retain its reviewed base' using errcode='23514'; end if;
 end if;
 return new;
end; $$;

alter table gl_journals drop constraint gl_journals_cash_flow_check,
  add check(cash_flow in ('NONE','OPERATING','INVESTING','FINANCING','INTERNAL','MIXED'));

create table gl_voucher_cash_allocations (
  journal_id bigint not null,
  ordinal integer not null,
  account_id bigint not null references gl_accounts(id),
  reporting_id bigint not null references gl_account_reporting(id),
  cash_flow varchar(12) not null check(cash_flow in ('OPERATING','INVESTING','FINANCING')),
  amount numeric(18,2) not null check(amount<>0),
  primary key (journal_id, ordinal, account_id),
  foreign key (journal_id,ordinal) references gl_voucher_rows(journal_id,ordinal)
);
create trigger voucher_cash_allocations_retained before update or delete on gl_voucher_cash_allocations
  for each row execute function fcms_gl_evidence_guard();

create function fcms_gl_cash_allocation_guard() returns trigger language plpgsql as $$
begin
 if not exists (
  select 1 from gl_journals j join gl_voucher_entries e on e.journal_id=j.id
  join gl_accounts a on a.id=e.account_id
  join gl_account_reporting r on r.id=new.reporting_id
  where j.id=new.journal_id and j.state='DRAFT' and e.ordinal=new.ordinal
   and a.id=new.account_id and not a.cash_account and r.account_id=a.id and r.state='APPROVED'
   and r.cash_flow=new.cash_flow and new.amount=e.amount*case when e.side='CREDIT' then 1 else -1 end
 ) then raise exception 'Invalid cash classification evidence' using errcode='23514'; end if;
 return new;
end $$;
create trigger voucher_cash_allocations_capture before insert on gl_voucher_cash_allocations
 for each row execute function fcms_gl_cash_allocation_guard();

create view fcms_posted_voucher_cash_allocations as
 select j.id journal_id,j.effective_date,x.ordinal,x.account_id,x.cash_flow,
        x.amount*case when j.reverses_id is null then 1 else -1 end amount
 from gl_journals j join gl_voucher_cash_allocations x on x.journal_id=coalesce(j.reverses_id,j.id)
 where j.state='POSTED';

do $$
declare definition text; revised text;
begin
 select pg_get_functiondef('fcms_gl_post_guard()'::regprocedure) into definition;
 revised:=replace(definition,
    'if new.kind<>''OPENING'' and ((cash_delta<>0 and new.cash_flow not in (''OPERATING'',''INVESTING'',''FINANCING'')) or (cash_delta=0 and new.cash_flow<>case when has_cash then ''INTERNAL'' else ''NONE'' end))',
    'if new.kind<>''OPENING'' and new.cash_flow<>''MIXED'' and ((cash_delta<>0 and new.cash_flow not in (''OPERATING'',''INVESTING'',''FINANCING'')) or (cash_delta=0 and new.cash_flow<>case when has_cash then ''INTERNAL'' else ''NONE'' end))');
 if revised=definition then raise exception 'Cash guard signature changed'; end if;
 execute revised;
end $$;

create function fcms_gl_cash_total_guard() returns trigger language plpgsql as $$
declare source bigint; actual numeric; allocations numeric; kinds integer; selected text;
begin
 if new.state not in ('POSTED','SUBMITTED') or new.state=old.state then return new; end if;
 source:=coalesce(new.reverses_id,new.id);
 select count(distinct cash_flow),coalesce(sum(amount),0),min(cash_flow)
 into kinds,allocations,selected from gl_voucher_cash_allocations where journal_id=source;
 if kinds=0 and new.cash_flow<>'MIXED' then return new; end if;
 select coalesce(sum(l.debit-l.credit),0) into actual
 from gl_lines l join gl_accounts a on a.id=l.account_id where l.journal_id=new.id and a.cash_account;
 if kinds=0 or actual<>allocations*(case when new.reverses_id is null then 1 else -1 end)
    or new.cash_flow<>(case when kinds>1 or actual=0 then 'MIXED' else selected end)
 then raise exception 'Cash allocations do not reconcile' using errcode='23514'; end if;
 return new;
end $$;
create trigger voucher_cash_allocations_total before update on gl_journals
 for each row execute function fcms_gl_cash_total_guard();
