-- Retire capture/configuration while retaining every posted journal, register value and audit.
set local lock_timeout='10s';
lock table gl_client_finance_operations,gl_client_finance_journals,gl_journals,
 saccos,amcos,unions,microfinance_clients,other_clients in share row exclusive mode;

-- Withdraw complete unposted groups through the existing guarded transition. No balances move.
do $$ declare command record;begin
 for command in select id,maker_id from gl_client_finance_operations where state='SUBMITTED' order by id loop
  perform set_config('fcms.client_finance_operation',command.id::text,true);
  update gl_journals set state='CANCELLED',review_comment='Client finance workflow retired by V42',version=version+1
   where id in (select journal_id from gl_client_finance_journals where operation_id=command.id) and state='SUBMITTED';
  update gl_client_finance_operations set state='CANCELLED',review_reason='Client finance workflow retired by V42',version=version+1 where id=command.id;
  insert into audit_events(actor_id,action,resource,resource_id,detail)
   values(command.maker_id,'client.finance.retired','gl_client_finance_operations',command.id,
    'V42 migration cancelled unposted request; original maker retained; no register or ledger movement');
 end loop;
 perform set_config('fcms.client_finance_operation','',true);
end; $$;
set constraints all immediate;

-- Generic retention marker: no surviving runtime dependency on the retired source workflow.
create table gl_retired_source_journals (
 journal_id bigint primary key references gl_journals(id),
 source_name varchar(80) not null,source_id bigint not null,
 retired_at timestamptz not null default current_timestamp
);
insert into gl_retired_source_journals(journal_id,source_name,source_id)
 select journal_id,'client_finance',operation_id from gl_client_finance_journals;
create trigger retired_source_markers_retained before insert or update or delete on gl_retired_source_journals
 for each row execute function fcms_gl_evidence_guard();
create function fcms_retired_source_journal_guard() returns trigger language plpgsql as $$
begin
 if exists(select 1 from gl_retired_source_journals where journal_id=new.id or journal_id=new.reverses_id)
  or new.client_direct_policy_id is not null then
  raise exception 'Retired source accounting evidence is immutable' using errcode='23514';
 end if;
 return new;
end; $$;
create trigger retired_source_journal_guard before insert or update on gl_journals
 for each row execute function fcms_retired_source_journal_guard();

drop trigger client_finance_complete on gl_client_finance_operations;
drop trigger client_finance_journals_complete on gl_client_finance_journals;
drop trigger client_finance_post_complete on gl_journals;
drop trigger client_balance_complete on client_finance_balances;
drop trigger client_credit_template_guard on gl_posting_mappings;
drop trigger client_balance_guard on client_finance_balances;
drop trigger client_mapping_guard on gl_client_finance_mappings;
drop trigger client_operation_guard on gl_client_finance_operations;
drop function fcms_client_balance_guard();
drop function fcms_client_mapping_guard();
drop function fcms_client_operation_guard();
drop function fcms_client_finance_assert();
drop function fcms_client_balance_assert();
drop function fcms_client_credit_template_guard();

-- Remove only V41's exceptions, retaining subsequent shared voucher constraints.
do $$ declare definition text;begin
 select pg_get_functiondef('fcms_gl_journal_guard()'::regprocedure) into definition;
 definition:=replace(definition,
 ' and not (new.state=''CANCELLED'' and exists(select 1 from gl_client_finance_journals x join gl_client_finance_operations o on o.id=x.operation_id where x.journal_id=new.id and o.id::text=current_setting(''fcms.client_finance_operation'',true) and o.maker_id=new.maker_id and new.checker_id is null))','');
 execute definition;
 select pg_get_functiondef('fcms_gl_post_guard()'::regprocedure) into definition;
 definition:=replace(definition,
 '(new.maker_id=o.maker_id and not exists(select 1 from gl_client_finance_journals x join gl_client_finance_operations c on c.id=x.operation_id where x.journal_id=new.id and fcms_client_correction_owns(o.id,c.id) and c.review_required and c.maker_id=new.maker_id))',
 'new.maker_id=o.maker_id');
 execute definition;
end; $$;
drop function fcms_client_correction_owns(bigint,bigint);

do $$ declare table_name text;begin
 foreach table_name in array array['saccos','amcos','unions','microfinance_clients'] loop
  execute format('drop trigger client_money_guard on %I',table_name);
  execute format('drop trigger client_money_capture on %I',table_name);
 end loop;
 foreach table_name in array array['client_finance_balances','client_finance_applications','client_finance_application_lines',
  'gl_client_finance_policies','gl_client_finance_mappings','gl_client_finance_operations',
  'gl_client_finance_lines','gl_client_finance_allocations','gl_client_finance_journals'] loop
  execute format('create trigger retired_workflow_evidence before insert or update or delete on %I for each row execute function fcms_gl_evidence_guard()',table_name);
 end loop;
end; $$;
drop function fcms_client_money_guard();
drop function fcms_client_money_capture();
drop function fcms_client_money_fields(text);

delete from user_claim_denials where claim in ('client.finance.write','client.finance.review','client.finance.policy');
delete from user_claims where claim in ('client.finance.write','client.finance.review','client.finance.policy');
delete from role_claims where claim in ('client.finance.write','client.finance.review','client.finance.policy');
delete from claims where name in ('client.finance.write','client.finance.review','client.finance.policy');

-- Operational state is independent of archive visibility and payment state for every category.
alter table other_clients add column operational_status varchar(8) not null default 'ACTIVE'
 check(operational_status in ('ACTIVE','INACTIVE'));
