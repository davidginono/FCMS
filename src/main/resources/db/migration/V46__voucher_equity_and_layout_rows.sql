-- Additive metadata only; existing ledger and reviewed reporting history are retained.
create table gl_voucher_equity (
 journal_id bigint primary key references gl_vouchers(journal_id),
 payload jsonb not null check(jsonb_typeof(payload)='object'),
 reason varchar(500) not null check(length(btrim(reason))>0)
);
create trigger voucher_equity_retained before update or delete on gl_voucher_equity
 for each row execute function fcms_gl_evidence_guard();

create function fcms_equity_choice_guard() returns trigger language plpgsql as $$
declare selection jsonb; source jsonb; revision bigint; position integer; category text; item jsonb; names text[]='{}';
begin
 if TG_TABLE_NAME='gl_equity_reporting' then
  if new.kind='SETUP' then
   if new.payload ? 'movements' then
    if jsonb_typeof(new.payload->'movements')<>'array' or jsonb_array_length(new.payload->'movements')>30 then
     raise exception 'At most thirty movement rows are allowed' using errcode='23514'; end if;
    for item in select * from jsonb_array_elements(new.payload->'movements') loop
     if coalesce(length(btrim(item->>'name')),0) not between 1 and 100 or length(item->>'nameSw')>100
       or (item->>'name')~'[[:cntrl:]]' or (item->>'nameSw')~'[[:cntrl:]]'
       or coalesce(item->>'category','') not in ('CONTRIBUTION','DISTRIBUTION','TRANSFER','EARNINGS_TRANSFER','OCI','ADJUSTMENT')
       or lower(btrim(item->>'name'))=any(names) then raise exception 'Invalid movement row' using errcode='23514'; end if;
     names=array_append(names,lower(btrim(item->>'name')));
     if coalesce(item->>'key','')<>'' then
      if (item->>'key')!~'^custom-[1-9][0-9]*-[0-9]+$' then raise exception 'Invalid movement identity' using errcode='23514'; end if;
      revision=split_part(item->>'key','-',2)::bigint;position=split_part(item->>'key','-',3)::integer;
      if revision=new.id then source=new.payload->'movements'->position;
      else select payload->'movements'->position into source from gl_equity_reporting where id=revision and kind='SETUP' and state in ('APPROVED','RETIRED'); end if;
      if source is null or source is distinct from item then raise exception 'Movement identity must retain its original definition' using errcode='23514'; end if;
     end if;
    end loop;
   end if;
   return new;
  end if;
  selection=new.payload;
 else
  if not exists(select 1 from gl_vouchers v join gl_journals j on j.id=v.journal_id where v.journal_id=new.journal_id and j.state='DRAFT' and v.activity_id is null)
   then raise exception 'Equity capture requires a manual draft voucher' using errcode='23514'; end if;
  selection=new.payload;
  category=selection->>'category';
  if coalesce(selection->>'rowKey','')<>'' and not exists(select 1 from gl_journals where id=new.journal_id and kind='JOURNAL')
   then raise exception 'Custom movement rows require a journal voucher' using errcode='23514'; end if;
  if coalesce(category,'') not in ('CONTRIBUTION','DISTRIBUTION','TRANSFER','EARNINGS_TRANSFER','OCI','ADJUSTMENT')
   or category in ('TRANSFER','EARNINGS_TRANSFER') and not exists(select 1 from gl_journals where id=new.journal_id and kind='JOURNAL')
   then raise exception 'Invalid voucher movement type' using errcode='23514'; end if;
 end if;
 if coalesce(selection->>'rowKey','')<>'' then
  if (selection->>'rowKey')!~'^custom-[1-9][0-9]*-[0-9]+$' then raise exception 'Invalid movement reference' using errcode='23514'; end if;
  revision=split_part(selection->>'rowKey','-',2)::bigint;position=split_part(selection->>'rowKey','-',3)::integer;
  select payload->'movements'->position into source from gl_equity_reporting where id=revision and kind='SETUP' and state in ('APPROVED','RETIRED');
  if source is null or row(source->>'category',source->>'name',source->>'nameSw') is distinct from row(selection->>'category',selection->>'name',selection->>'nameSw')
   then raise exception 'Movement must match its reviewed layout revision' using errcode='23514'; end if;
 end if;
 return new;
end; $$;
create trigger equity_choice_guard before insert or update on gl_equity_reporting for each row execute function fcms_equity_choice_guard();
create trigger voucher_equity_choice_guard before insert on gl_voucher_equity for each row execute function fcms_equity_choice_guard();

-- A posting cannot commit without independently approved metadata matching its captured choice.
create function fcms_voucher_equity_post_guard() returns trigger language plpgsql as $$
begin
 if exists(select 1 from gl_voucher_equity e where e.journal_id=new.id and not exists(
   select 1 from gl_equity_reporting r where r.kind='JOURNAL' and r.target_id=new.id and r.state='APPROVED'
    and r.payload=e.payload and r.maker_id=new.maker_id and r.checker_id=new.checker_id))
 then raise exception 'Posted equity vouchers require their reviewed movement' using errcode='23514'; end if;
 return null;
end; $$;
create constraint trigger voucher_equity_post_guard after update on gl_journals deferrable initially deferred
 for each row when(new.state='POSTED' and old.state<>'POSTED') execute function fcms_voucher_equity_post_guard();
