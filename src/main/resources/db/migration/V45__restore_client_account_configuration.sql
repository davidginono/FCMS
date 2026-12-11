-- Restore configuration only. V42's capture, balances, policies and posted evidence stay frozen.
set local lock_timeout='10s';
lock table gl_client_finance_mappings in share row exclusive mode;
drop trigger retired_workflow_evidence on gl_client_finance_mappings;
alter table gl_client_finance_mappings
 add column template_id bigint references gl_posting_mappings(id),
 add column request_key uuid not null default gen_random_uuid(),
 add column payload_hash varchar(64) not null default repeat('0',64);
-- Pin legacy evidence only when the same revision was already approved at proposal time.
-- Later revisions cannot reconstruct an earlier proposal's account choices.
update gl_client_finance_mappings c set template_id=m.id
 from gl_posting_mappings m where m.transaction_id=c.transaction_id and m.state='APPROVED'
 and m.reviewed_at<=c.created_at;
alter table gl_client_finance_mappings alter column request_key drop default;
alter table gl_client_finance_mappings alter column payload_hash drop default;
create unique index client_account_request on gl_client_finance_mappings(maker_id,request_key);
create index client_account_register on gl_client_finance_mappings(category,id desc);
create function fcms_client_account_mapping_guard() returns trigger language plpgsql as $$
begin
 if TG_OP='DELETE' then
  raise exception 'Client account mapping evidence is retained' using errcode='23514';
 elsif TG_OP='INSERT' then
  if new.state<>'PENDING' or new.version<>0 or new.checker_id is not null or new.reviewed_at is not null
   or new.review_reason<>'' or new.template_id is null or length(trim(new.reason))=0
   or new.category not in ('saccos','amcos','unions','microfinance','others')
   or new.field not in ('CASH','WHT','INSTALL','TRAINING','MOBILE','REINSTALL','SMS','HOSTING','ESS','BACKUP','PROGRAMMER','COMMISSION','MOBILE_COST','BACKUP_COST','CREDIT')
   or not exists(select 1 from gl_posting_mappings m where m.id=new.template_id and m.transaction_id=new.transaction_id and m.state='APPROVED') then
   raise exception 'Invalid client account proposal' using errcode='23514';
  end if;
 else
  if row(new.category,new.field,new.transaction_id,new.template_id,new.maker_id,new.reason,new.created_at,new.request_key,new.payload_hash)
    is distinct from row(old.category,old.field,old.transaction_id,old.template_id,old.maker_id,old.reason,old.created_at,old.request_key,old.payload_hash)
   or new.version<>old.version+1
   or not ((old.state='PENDING' and new.state in ('APPROVED','REJECTED')) or (old.state='APPROVED' and new.state='RETIRED')) then
   raise exception 'Client account mapping evidence is immutable' using errcode='23514';
  end if;
  if old.state='APPROVED' and row(new.checker_id,new.review_reason,new.reviewed_at)
    is distinct from row(old.checker_id,old.review_reason,old.reviewed_at) then
   raise exception 'Original client account approval is retained' using errcode='23514';
  end if;
 end if;
 return new;
end; $$;
create trigger client_account_mapping_guard before insert or update or delete on gl_client_finance_mappings
 for each row execute function fcms_client_account_mapping_guard();

insert into claims(name) values ('client.accounts.read'),('client.accounts.configure'),('client.accounts.review');
insert into role_claims(role_id,claim)
 select r.role_id,c.name from roles r cross join claims c
 where (r.role_name='Accounts Clerk' and c.name in ('client.accounts.read','client.accounts.configure'))
    or (r.role_name='Director' and c.name in ('client.accounts.read','client.accounts.review'))
 on conflict do nothing;
