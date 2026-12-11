-- The register groups identical profiles. Annual records and existing references retain their original IDs.
set local lock_timeout = '10s';
lock table saccos, amcos, unions, microfinance_clients, other_clients in access exclusive mode;

do $$
declare
    category record;
begin
    for category in
        select * from (values
            ('saccos', 'saccos_name', 'SAC'),
            ('amcos', 'client_name', 'AMC'),
            ('unions', 'client_name', 'UNI'),
            ('microfinance_clients', 'client_name', 'MFI'),
            ('other_clients', 'client_name', 'OTH')
        ) as categories(client_table, name_column, number_prefix)
    loop
        execute format('alter table %1$I add column canonical_client_id bigint references %1$I(id)
            check (canonical_client_id > id)', category.client_table);

        execute format($sql$
            with grouped_profiles as (
                select id, max(id) over (partition by
                    lower(regexp_replace(btrim(%2$I), '\s+', ' ', 'g')),
                    lower(regexp_replace(btrim(region), '\s+', ' ', 'g')),
                    entry_date, member_count, operational_status, contract_status,
                    nullif(btrim(contact_name), ''), nullif(btrim(contact_phone), ''),
                    lower(nullif(btrim(contact_email), '')), nullif(btrim(contract_file), '')
                ) as representative_id
                from %1$I
                where nullif(btrim(%2$I), '') is not null
                  and upper(btrim(%2$I)) <> %3$L || '-' || id
                  and nullif(btrim(region), '') is not null
                  and entry_date is not null
            ), linked as (
                update %1$I client
                   set canonical_client_id = grouped.representative_id, version = client.version + 1
                  from grouped_profiles grouped
                 where client.id = grouped.id and client.id < grouped.representative_id
                returning client.id, client.canonical_client_id
            )
            insert into audit_events(actor_id, action, resource, resource_id, detail, correlation_id)
            select (select id from users order by id limit 1), 'client.profile.consolidated', %1$L, id,
                   'V54 system migration using the bootstrap audit identity. Canonical client ID=' || canonical_client_id,
                   'migration-V54'
              from linked
        $sql$, category.client_table, category.name_column, category.number_prefix);
    end loop;
end $$;
