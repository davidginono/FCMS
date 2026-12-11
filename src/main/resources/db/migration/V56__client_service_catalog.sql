create sequence fcms_type_slug_seq;
-- The number and category-qualified key of every legacy client remain valid.
create table fcms_catalog (
    id bigint generated always as identity primary key,
    kind varchar(8) not null check (kind in ('TYPE','SERVICE')),
    name_en varchar(160) not null check (length(btrim(name_en))>0),
    name_sw varchar(160) not null check (length(btrim(name_sw))>0),
    slug varchar(32) unique,
    prefix varchar(12) unique,
    basis varchar(8) check (basis in ('YEAR','MONTH','JOB')),
    default_fee numeric(14,2) check (default_fee>=0),
    active boolean not null default true,
    revision bigint not null default 1,
    check ((kind='TYPE' and slug is not null and prefix is not null and basis is null)
        or (kind='SERVICE' and slug is null and prefix is null and basis is not null))
);
create unique index fcms_catalog_name on fcms_catalog(kind,lower(btrim(name_en)));
insert into fcms_catalog(kind,name_en,name_sw,slug,prefix) values
 ('TYPE','SACCOS','SACCOS','saccos','SAC'),('TYPE','AMCOS','AMCOS','amcos','AMC'),
 ('TYPE','Unions','Miungano','unions','UNI'),('TYPE','Microfinance','Taasisi ndogo za fedha','microfinance','MFI'),
 ('TYPE','Other clients','Wateja wengine','others','OTH');
insert into fcms_catalog(kind,name_en,name_sw,basis) values
 ('SERVICE','Annual System Fee','Ada ya mwaka ya mfumo','YEAR'),
 ('SERVICE','Cloud Backup','Hifadhi ya wingu','YEAR'),('SERVICE','Training','Mafunzo','JOB'),
 ('SERVICE','Mobile App Reinstallation','Kusakinisha upya programu ya simu','JOB'),
 ('SERVICE','Hosting Fee','Ada ya kuhifadhi mfumo','MONTH'),('SERVICE','ESS','ESS','YEAR'),
 ('SERVICE','Programming','Uandaaji wa programu','JOB');

create table fcms_service_types (
    service_id bigint not null references fcms_catalog(id),
    type_id bigint not null references fcms_catalog(id),
    primary key(service_id,type_id)
);
create table fcms_service_activities (
    activity_id bigint primary key references gl_activities(id),
    service_id bigint not null references fcms_catalog(id)
);
-- Existing posting evidence is mapped by Activity identity. Account configuration stays under accounting control.
do $$
declare a record; title text; sid bigint;
begin
 for a in select id,name,client_mode from gl_activities where client_mode in ('FEE','COST') order by id loop
    title := case lower(btrim(a.name))
       when 'system fee' then 'Annual System Fee' when 'annual fee' then 'Annual System Fee'
       when 'reinstallation' then 'Mobile App Reinstallation' when 'programmer cost' then 'Programming'
       when 'programmer fee' then 'Programming' else btrim(a.name) end;
    select id into sid from fcms_catalog where kind='SERVICE' and lower(name_en)=lower(title);
    if sid is null then
        insert into fcms_catalog(kind,name_en,name_sw,basis) values ('SERVICE',title,title,'YEAR') returning id into sid;
    end if;
    insert into fcms_service_activities values(a.id,sid);
 end loop;
end $$;
insert into fcms_service_types select s.id,t.id from fcms_catalog s cross join fcms_catalog t
 where s.kind='SERVICE' and t.kind='TYPE' and t.slug<>'others';

create table fcms_catalog_fields (
    id bigint generated always as identity primary key,
    catalog_id bigint not null references fcms_catalog(id),
    scope varchar(9) not null check(scope in ('CLIENT','AGREEMENT','ENTRY')),
    name_en varchar(100) not null, name_sw varchar(100) not null,
    data_type varchar(8) not null check(data_type in ('TEXT','INTEGER','DECIMAL','DATE','BOOLEAN','CHOICE')),
    required boolean not null, choices text[] not null default '{}',
    introduced bigint not null, retired bigint check(retired>introduced)
);
create unique index fcms_catalog_active_field on fcms_catalog_fields(catalog_id,scope,lower(name_en)) where retired is null;

create table fcms_clients (
    id bigint generated always as identity primary key,
    type_slug varchar(32) not null references fcms_catalog(slug),
    client_name varchar(255) not null, entry_date date not null, region varchar(255) not null,
    member_count integer check(member_count>=0), contact_name varchar(150), contact_phone varchar(40), contact_email varchar(190),
    contract_status varchar(12), contract_file text, operational_status varchar(10) not null check(operational_status in ('ACTIVE','INACTIVE')),
    version bigint not null default 0, updated_at timestamptz not null default now(),
    financial_year_id bigint references financial_year(id), client_status_id bigint, canonical_client_id bigint
);
create index fcms_clients_type_name on fcms_clients(type_slug,client_name,id);
create table fcms_client_attributes (
    client_key varchar(60) primary key, type_id bigint not null references fcms_catalog(id), revision bigint not null,
    field_values jsonb not null check(jsonb_typeof(field_values)='object')
);
alter view client_profile_directory rename to fcms_legacy_client_directory;
create view client_profile_directory as
 select * from fcms_legacy_client_directory
 union all
 select t.slug||':'||c.id,t.prefix||'-'||c.id,t.slug,c.client_name,c.region
 from fcms_clients c join fcms_catalog t on t.slug=c.type_slug;

create table fcms_service_agreements (
    id bigint generated always as identity primary key, client_key varchar(60) not null,
    service_id bigint not null references fcms_catalog(id), revision bigint not null,
    request_key uuid not null, maker_id bigint not null references users(id), unique(maker_id,request_key),
    agreed_fee numeric(14,2) not null check(agreed_fee>0), field_values jsonb not null,
    unique(id,client_key,service_id)
);
create table fcms_service_entries (
    id bigint generated always as identity primary key, client_key varchar(60) not null,
    service_id bigint not null references fcms_catalog(id), revision bigint not null,
    agreement_id bigint, basis varchar(8) not null check(basis in ('YEAR','MONTH','JOB')),
    period_start date not null, financial_year_id bigint not null references financial_year(id),
    request_key uuid not null, maker_id bigint not null references users(id), unique(maker_id,request_key),
    agreed_fee numeric(14,2) not null check(agreed_fee>0), field_values jsonb not null,
    foreign key(agreement_id,client_key,service_id) references fcms_service_agreements(id,client_key,service_id)
);
create unique index fcms_entry_year on fcms_service_entries(client_key,service_id,financial_year_id) where basis='YEAR';
create unique index fcms_entry_month on fcms_service_entries(client_key,service_id,period_start) where basis='MONTH';
create index fcms_entry_client on fcms_service_entries(client_key,id);
insert into claims(name) values ('catalog.manage');
insert into role_claims select role_id,'catalog.manage' from role_claims where claim='workspace.admin';
