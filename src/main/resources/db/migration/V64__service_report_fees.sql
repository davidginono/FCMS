-- Existing service fields require explicit confirmation. Voucher evidence remains unchanged.
alter table fcms_catalog_fields
    add column fee_receivable boolean not null default false,
    add column main_fee boolean not null default false,
    add constraint fcms_fee_scope check (not fee_receivable or (scope='SERVICE' and account_id is not null)),
    add constraint fcms_main_fee check (not main_fee or fee_receivable);

create function fcms_validate_fee_classification() returns trigger language plpgsql as $$
begin
    if new.fee_receivable and not exists (
        select from gl_accounts where id=new.account_id and classification='ASSET'
          and depth=4 and active and not cash_account
    ) then
        raise exception 'Invalid service fee account' using errcode='23514';
    end if;
    return new;
end $$;
create trigger fcms_check_fee_account before insert or update of account_id,fee_receivable,main_fee
    on fcms_catalog_fields for each row execute function fcms_validate_fee_classification();
