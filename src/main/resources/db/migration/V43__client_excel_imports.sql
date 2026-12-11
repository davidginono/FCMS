-- Preserve reviewed SACCOS batches and associations while opening the same bounded flow to all categories.
alter table saccos_import_batches rename to client_import_batches;
alter table client_import_batches add column category varchar(20) not null default 'saccos'
 check(category in ('saccos','amcos','unions','microfinance','others'));
alter table saccos_import_clients rename to client_import_clients;
drop trigger saccos_import_guard on client_import_batches;
drop trigger saccos_import_client_guard on client_import_clients;
drop function fcms_saccos_import_guard();
drop function fcms_saccos_import_client_guard();
alter function fcms_saccos_import_total(jsonb,text) rename to fcms_client_import_total;
alter table client_import_clients drop constraint saccos_import_clients_client_id_fkey;
alter table client_import_clients drop constraint saccos_import_clients_client_id_key;
alter table client_import_clients add column category varchar(20) not null default 'saccos'
 check(category in ('saccos','amcos','unions','microfinance','others'));
alter table client_import_clients add unique(category,client_id);
alter table client_import_clients add column saccos_id bigint generated always as (case when category='saccos' then client_id end) stored references saccos(id);
alter table client_import_clients add column amcos_id bigint generated always as (case when category='amcos' then client_id end) stored references amcos(id);
alter table client_import_clients add column union_id bigint generated always as (case when category='unions' then client_id end) stored references unions(id);
alter table client_import_clients add column microfinance_id bigint generated always as (case when category='microfinance' then client_id end) stored references microfinance_clients(id);
alter table client_import_clients add column other_id bigint generated always as (case when category='others' then client_id end) stored references other_clients(id);
create index client_import_category_drafts on client_import_batches(category,owner_id,created_at desc,id desc) where state='DRAFT';
create function fcms_client_import_guard() returns trigger language plpgsql as $$
begin
 if tg_op='DELETE' then raise exception 'Import evidence is retained' using errcode='23514';end if;
 if old.state<>'DRAFT' or new.state not in ('COMMITTED','CANCELLED','EXPIRED')
  or row(new.category,new.token,new.owner_id,new.request_key,new.digest,new.row_count,new.total_annual_fee,new.total_paid,new.created_at,new.expires_at)
   is distinct from row(old.category,old.token,old.owner_id,old.request_key,old.digest,old.row_count,old.total_annual_fee,old.total_paid,old.created_at,old.expires_at)
  or (new.state='COMMITTED' and new.payload is distinct from old.payload)
  or (new.state='EXPIRED' and old.expires_at>current_timestamp) then
  raise exception 'Invalid import transition' using errcode='23514';end if;
 if new.state='COMMITTED' and (old.expires_at<=current_timestamp
  or (select count(*) from client_import_clients where batch_id=old.id and category=old.category)<>old.row_count)
 then raise exception 'Incomplete or expired import' using errcode='23514';end if;
 return new;
end; $$;
create trigger client_import_guard before update or delete on client_import_batches for each row execute function fcms_client_import_guard();
create function fcms_client_import_client_guard() returns trigger language plpgsql as $$
declare batch client_import_batches;
begin
 if tg_op<>'INSERT' then raise exception 'Import associations are immutable' using errcode='23514';end if;
 select * into batch from client_import_batches where id=new.batch_id for update;
 if batch.state is distinct from 'DRAFT' or new.ordinal>batch.row_count or new.category<>batch.category
 then raise exception 'Invalid import association' using errcode='23514';end if;
 return new;
end; $$;
create trigger client_import_client_guard before insert or update or delete on client_import_clients for each row execute function fcms_client_import_client_guard();
