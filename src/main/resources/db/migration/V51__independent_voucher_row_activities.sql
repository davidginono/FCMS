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
 where m.id=r.mapping_id and m.voucher_kind=j.kind and t.activity_id=coalesce(r.activity_id,v.activity_id) and rule.component=r.component and rule.debit_account_id=r.debit_account_id and rule.credit_account_id=r.credit_account_id))))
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

create constraint trigger voucher_equity_rows_complete after insert on gl_voucher_equity
deferrable initially deferred for each row execute function fcms_gl_voucher_assert();
