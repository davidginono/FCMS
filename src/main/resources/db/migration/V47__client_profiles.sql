do $$
declare
    client_table text;
begin
    foreach client_table in array array['saccos', 'amcos', 'unions', 'microfinance_clients', 'other_clients']
    loop
        execute format('alter table %I
            add column member_count integer check (member_count >= 0),
            add column contact_name varchar(150),
            add column contact_phone varchar(40),
            add column contact_email varchar(190),
            add column contract_status varchar(12) check (contract_status in (''PENDING'', ''SIGNED'', ''EXPIRED''))',
            client_table);
    end loop;
end $$;

-- Public read-only directory contract for authorized accounting reporting.
create view client_profile_directory as
    select 'saccos:'||id as client_key,'SAC-'||id as client_number,'saccos'::text as category,saccos_name as name,region from saccos
    union all select 'amcos:'||id,'AMC-'||id,'amcos',client_name,region from amcos
    union all select 'unions:'||id,'UNI-'||id,'unions',client_name,region from unions
    union all select 'microfinance:'||id,'MFI-'||id,'microfinance',client_name,region from microfinance_clients
    union all select 'others:'||id,'OTH-'||id,'others',client_name,region from other_clients;
