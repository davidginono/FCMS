-- Retire archive visibility without deleting clients or changing financial evidence.
set local lock_timeout='10s';
lock table saccos,amcos,unions,microfinance_clients,other_clients in access exclusive mode;

do $$ declare client_table text; begin
 foreach client_table in array array['saccos','amcos','unions','microfinance_clients','other_clients'] loop
  -- Audit the replaced flag before dropping it. Attribute retained evidence to the last
  -- archive actor, or the bootstrap user when old rows have no archive event. This is
  -- explicitly a system migration, not a new action performed by that user.
  execute format($sql$
   insert into audit_events(actor_id,action,resource,resource_id,detail,correlation_id)
   select coalesce((select a.actor_id from audit_events a where a.resource=%L
     and a.resource_id=c.id and a.action='client.archive' order by a.id desc limit 1),
     (select id from users order by id limit 1)),
    'client.archive.retired',%L,c.id,
    'V44 system migration; retained archive actor or bootstrap identity; visible=false; operational_status='
     ||c.operational_status||'->INACTIVE; version='||c.version||'->'||(c.version+1)
     ||'; client, contract and financial history retained',
    'migration-V44'
   from %I c where not c.visible
  $sql$,client_table,client_table,client_table);
  execute format('update %I set operational_status=''INACTIVE'',version=version+1,updated_at=current_timestamp where not visible',client_table);
 end loop;
end; $$;

-- This public client-owned directory is still used by ledger/work history joins.
-- Its surviving contract is the original ID/name pair; no visibility gate remains.
drop view client_saccos_directory;
alter table saccos drop column visible;
alter table amcos drop column visible;
alter table unions drop column visible;
alter table microfinance_clients drop column visible;
alter table other_clients drop column visible;
create view client_saccos_directory as select id,saccos_name from saccos;

-- Replace the dropped visibility-predicate indexes for the same bounded register queries.
create index saccos_year_status_name_idx on saccos(financial_year_id,client_status_id,saccos_name);
create index saccos_status_year_name_idx on saccos(client_status_id,financial_year_id,saccos_name);
create index saccos_region_idx on saccos(lower(region));
create index amcos_year_name_idx on amcos(financial_year_id,client_name,id);
create index unions_year_status_name_idx on unions(financial_year_id,client_status_id,client_name);
create index unions_region_idx on unions(lower(region));
create index microfinance_year_status_name_idx on microfinance_clients(financial_year_id,client_status_id,client_name);
create index microfinance_region_idx on microfinance_clients(lower(region));
create index other_clients_year_status_name_idx on other_clients(financial_year_id,client_status_id,client_name);
create index other_clients_region_idx on other_clients(lower(region));
