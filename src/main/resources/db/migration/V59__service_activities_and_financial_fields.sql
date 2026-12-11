alter table fcms_catalog add column maker_id bigint references users(id),
    add column create_key uuid, add column request_fingerprint text,
    add unique(maker_id,create_key);

alter table fcms_service_activities add column primary_activity boolean not null default false;
create unique index fcms_service_primary_activity on fcms_service_activities(service_id) where primary_activity;

with ranked as (
    select distinct on (link.service_id) link.activity_id
    from fcms_service_activities link join gl_activities a on a.id=link.activity_id
    order by link.service_id,a.active desc,(a.client_mode='FEE') desc,a.id
)
update fcms_service_activities link set primary_activity=true
from ranked where link.activity_id=ranked.activity_id;

-- Give unmapped services a configuration identity. Existing Activity IDs and templates stay attached.
do $$
declare service record; activity bigint; activity_code text; maker bigint;
begin
    select u.id into maker from users u order by u.id limit 1;
    for service in select id,name_en from fcms_catalog c where kind='SERVICE'
      and not exists(select 1 from fcms_service_activities l where l.service_id=c.id) order by id
    loop
        loop
            activity_code:='ACT-'||lpad(nextval('gl_activity_code_sequence')::text,6,'0');
            exit when not exists(select 1 from gl_activities where code=activity_code);
        end loop;
        insert into gl_activities(code,name,description,created_by,request_key,payload_hash,client_mode)
            values(activity_code,service.name_en,'',maker,gen_random_uuid(),repeat('0',64),'NONE')
            returning id into activity;
        insert into fcms_service_activities(activity_id,service_id,primary_activity) values(activity,service.id,true);
    end loop;
end $$;

alter table fcms_catalog_fields add column posting_role varchar(8) not null default 'DETAIL',
    add column debit_account_id bigint references gl_accounts(id),
    add column credit_account_id bigint references gl_accounts(id),
    add check (
        (posting_role='DETAIL' and debit_account_id is null and credit_account_id is null)
        or (scope='ENTRY' and data_type='DECIMAL' and debit_account_id is not null
            and ((posting_role='FEE' and credit_account_id is not null and credit_account_id<>debit_account_id)
                or (posting_role='COST' and credit_account_id is null)))
    );

create table fcms_service_field_commands (
    catalog_id bigint not null references fcms_catalog(id),
    maker_id bigint not null references users(id),
    request_key uuid not null,
    payload text not null,
    primary key (catalog_id,maker_id,request_key)
);
alter table fcms_service_entries drop constraint fcms_service_entries_agreed_fee_check,
    add check(agreed_fee>=0);

alter table gl_service_voucher_rows add column financial_field_id bigint references fcms_catalog_fields(id);
create index fcms_service_field_evidence on gl_service_voucher_rows(service_entry_id,financial_field_id)
    where financial_field_id is not null;
