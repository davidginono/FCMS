alter table gl_account_reporting drop constraint gl_account_reporting_section_check,
 add check(section in ('','CURRENT_ASSETS','NON_CURRENT_ASSETS','CURRENT_LIABILITIES',
                       'NON_CURRENT_LIABILITIES','UNCLASSIFIED','INCOME_TAX'));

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
  if new.section='INCOME_TAX' then
   if a.depth<>4 or a.classification<>'EXPENSE' then
    raise exception 'Income tax requires an expense posting account' using errcode='23514';
   end if;
  elsif new.section<>'' and (a.depth<>2 or a.classification not in ('ASSET','LIABILITY') or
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

create view gl_report_income_tax_accounts as
select account_id from gl_account_reporting where state='APPROVED' and section='INCOME_TAX';
