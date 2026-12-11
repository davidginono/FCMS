-- The existing client_id continues to identify SACCOS for tasks and historical reports.
alter table work_items add column report_client_key varchar(32)
    check (report_client_key is null or (kind = 'REPORT' and client_id is null
        and report_client_key ~ '^(amcos|unions|microfinance|others):[1-9][0-9]{0,17}$'));

alter table work_items
    add column report_amcos_id bigint generated always as
        (case when report_client_key like 'amcos:%' then split_part(report_client_key, ':', 2)::bigint end)
        stored references amcos(id),
    add column report_union_id bigint generated always as
        (case when report_client_key like 'unions:%' then split_part(report_client_key, ':', 2)::bigint end)
        stored references unions(id),
    add column report_microfinance_id bigint generated always as
        (case when report_client_key like 'microfinance:%' then split_part(report_client_key, ':', 2)::bigint end)
        stored references microfinance_clients(id),
    add column report_other_id bigint generated always as
        (case when report_client_key like 'others:%' then split_part(report_client_key, ':', 2)::bigint end)
        stored references other_clients(id);

create index work_report_client_key_idx on work_items (report_client_key)
    where report_client_key is not null;
