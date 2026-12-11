"""One-time import of the FCMS phpMyAdmin export into a staged Spring FCMS database."""

import argparse
import csv
import datetime as dt
import hashlib
import io
import json
import os
import re
import subprocess
import sys
import uuid
from collections import Counter, defaultdict
from decimal import Decimal, InvalidOperation
from pathlib import Path


IDENTIFIER = r"\x60([a-zA-Z_][a-zA-Z_0-9]*)\x60"
INSERT = re.compile(r"INSERT INTO\s+" + IDENTIFIER + r"\s*\(([^()]*)\)\s+VALUES\s*", re.I)
VALUE = re.compile(r"\s*(NULL|'(?:[^'\\]|\\.|'')*'|[-+]?(?:\d+(?:\.\d*)?|\.\d+)(?:e[-+]?\d+)?)", re.I | re.S)
ESCAPE = {"0": "\0", "b": "\b", "n": "\n", "r": "\r", "t": "\t", "Z": "\x1a"}
CLIENTS = {
    "saccos": ("saccos", "saccos_name", "saccos_name"),
    "amcos": ("amcos", "amcos_name", "client_name"),
    "union": ("unions", "union_name", "client_name"),
    "microfinance": ("microfinance_clients", "microfinance_name", "client_name"),
    "others_clients": ("other_clients", "client_name", "client_name"),
}
LOOKUPS = {
    "financial_year", "status", "roles", "saccos_status", "micro_status",
    "types", "task_status", "leave_status", "report_groups", "report_status",
    "report_app_status", "expenses_status", "petty_categories", "trans_cat", "trans_category",
    "categories",
}
ARCHIVE = {"audit_trail", "client_lifecycle_audit", "client_status_reconciliation",
           "sales_invoice_audit", "user_audit", "staff_income"}
EXCLUDE = {"fcms_schema_migrations", "email", "expenses", "income", "petty_cash", "cloud_backup"}
WORK = {"tasks": "TASK", "staff_leaves": "LEAVE", "staff_report": "REPORT"}
SALES = {"prospective_clients": "PROSPECT", "sales_invoices": "INVOICE"}
TABLES = set(CLIENTS) | LOOKUPS | ARCHIVE | EXCLUDE | set(WORK) | set(SALES) | {"users", "bulk_sms"}
SENSITIVE = re.compile(r"password|token|(^|_)otp|secret|credential", re.I)


class ImportError(ValueError):
    """An import validation failure safe to show without source field values."""


def field_value(token):
    if token.upper() == "NULL":
        return None
    if not token.startswith("'"):
        return token
    return re.sub(r"\\(.)|''", lambda m: "'" if m[1] is None else ESCAPE.get(m[1], m[1]), token[1:-1], flags=re.S)


def read_export(raw):
    """Consume literal INSERT rows only. Source statements are never sent to PostgreSQL."""
    text = raw.decode("utf-8-sig")
    tables = defaultdict(list)
    cursor = 0
    while cursor < len(text):
        whitespace = re.match(r"\s+", text[cursor:])
        if whitespace:
            cursor += whitespace.end()
            continue
        if text[cursor] == ";":
            cursor += 1
            continue
        if text.startswith("--", cursor) or text.startswith("#", cursor):
            end = text.find("\n", cursor)
            cursor = len(text) if end < 0 else end + 1
            continue
        if text.startswith("/*", cursor):
            close = text.find("*/", cursor + 2)
            if close < 0:
                raise ImportError("Unterminated SQL comment")
            cursor = close + 2
            continue
        match = INSERT.match(text, cursor)
        if match:
            table = match[1].lower()
            columns = [c.lower() for c in re.findall(IDENTIFIER, match[2])]
            if table not in TABLES or len(columns) != len(set(columns)):
                raise ImportError("Unknown INSERT table or repeated column")
            if not re.fullmatch(r"\s*" + IDENTIFIER + r"(?:\s*,\s*" + IDENTIFIER + r")*\s*", match[2]):
                raise ImportError("Unexpected INSERT column declaration")
            cursor = match.end()
            while True:
                if text[cursor:cursor + 1] != "(":
                    raise ImportError(f"{table}: only literal VALUES tuples are accepted")
                cursor += 1
                row = {}
                for index, column in enumerate(columns):
                    item = VALUE.match(text, cursor)
                    if item is None:
                        raise ImportError(f"{table}: invalid literal at row {len(tables[table]) + 1}")
                    if not SENSITIVE.search(column):
                        row[column] = field_value(item[1])
                    cursor = skip_space(text, item.end())
                    expected = ")" if index + 1 == len(columns) else ","
                    if text[cursor:cursor + 1] != expected:
                        raise ImportError(f"{table}: inconsistent VALUES column count")
                    cursor += 1
                tables[table].append(row)
                cursor = skip_space(text, cursor)
                terminator = text[cursor:cursor + 1]
                cursor += 1
                if terminator == ";":
                    break
                if terminator != ",":
                    raise ImportError(f"{table}: invalid INSERT terminator")
                cursor = skip_space(text, cursor)
            continue
        directive = re.compile(r"(?:CREATE TABLE|ALTER TABLE|SET|START TRANSACTION|COMMIT)\b", re.I)
        if not directive.match(text, cursor):
            raise ImportError("Unsupported statement in the MySQL export")
        cursor = skip_directive(text, cursor)
    if not tables:
        raise ImportError("The export has no supported data rows")
    return dict(tables)


def skip_space(text, cursor):
    while cursor < len(text) and text[cursor].isspace():
        cursor += 1
    return cursor


def skip_directive(text, cursor):
    tokens = re.compile(r"'(?:[^'\\]|\\.|'')*'|\x60[^\x60]*\x60|;|[^'\x60;]+", re.S)
    for match in tokens.finditer(text, cursor):
        if match[0] == ";":
            return match.end()
    raise ImportError("Unterminated MySQL metadata")


def value(row, key):
    raw = row.get(key)
    return raw.strip() if raw is not None and raw.strip() else None


def date(row, key):
    raw = value(row, key)
    if raw is None or raw.startswith("0000-00-00"):
        return None
    return dt.date.fromisoformat(raw[:10]).isoformat()


def optional_client_date(row, key):
    try:
        return date(row, key)
    except ValueError:
        return None


def timestamp(row, key):
    raw = value(row, key)
    if raw is None or raw.startswith("0000-00-00"):
        return None
    # This export declares UTC for SQL TIMESTAMP. Its application DATETIME values are local EAT.
    return dt.datetime.fromisoformat(raw).replace(tzinfo=dt.timezone(dt.timedelta(hours=3))).isoformat()


def local_time(row, key):
    raw = value(row, key)
    return None if raw is None or raw.startswith("0000-00-00") else dt.datetime.fromisoformat(raw).isoformat()


def amount(row, key, default=None):
    raw = value(row, key)
    if raw is None:
        return default
    parsed = Decimal(raw.replace(",", ""))
    if not parsed.is_finite():
        raise ImportError("Non-finite amount")
    return str(parsed)


def lookup(tables, table, source_id, id_column, label_column):
    if source_id is None:
        return None
    return next((r[label_column] for r in tables.get(table, ()) if r[id_column] == source_id), None)


def options(row, values):
    return next((value(row, key) for key in values if value(row, key) is not None), None)


def numeric_id(row, key="id"):
    raw = value(row, key)
    return int(raw) if raw and raw.isdigit() and int(raw) > 0 else None


def clean_evidence(row):
    return {k: v for k, v in row.items() if not SENSITIVE.search(k)}


def client_row(table, row, tables):
    target, legacy_name, name = CLIENTS[table]
    id = numeric_id(row)
    joined = optional_client_date(row, "entry_date") if table == "saccos" else date(row, "entry_date")
    expiry = optional_client_date(row, "expire_date")
    result = {
        "id": id, name: options(row, (legacy_name, "others_name", "otherclients_name")),
        "entry_date": joined, "region": value(row, "region") or "",
        "expire_date": expiry if not joined or not expiry or expiry >= joined else None,
        "operational_status": "ACTIVE" if (value(row, "status") or "").lower() == "active" else "INACTIVE",
    }
    if table == "saccos" and not result[name]:
        result[name] = f"SAC-{id}"
    if not id or not result[name] or (not joined and table != "saccos"):
        raise ImportError("Missing client ID, name or required date")
    if table == "saccos":
        result["legacy_joining_date_unknown"] = joined is None
        result["date_paid"] = optional_client_date(row, "datepaid")
        result["invoice_status"] = "YES" if (value(row, "invoice") or "").upper() == "YES" else "NO"
    for old, new in (
        ("annual_fee","annual_fee"), ("amount","amount"),
        ("sys_install_fee","system_install_fee"), ("training_fee","training_fee"),
        ("android_fee","android_fee"), ("sys_reinstall_fee","system_reinstall_fee"),
        ("programmer_cost","programmer_cost"), ("tax","withholding_tax"), ("com","commission"),
        ("android_cost","android_cost"), ("bulk_sms","bulk_sms_fee"), ("hosting_fee","hosting_fee"),
        ("cloud_backup","cloud_backup_fee"), ("backup_cost","cloud_backup_cost"), ("ess","ess_fee")
    ):
        try:
            recorded = amount(row, old)
        except InvalidOperation:
            # The original legacy value remains in the imported client evidence.
            continue
        if recorded is not None and Decimal(recorded) >= 0 and Decimal(recorded).as_tuple().exponent >= -2:
            result[new] = recorded
    payment_table, payment_key, payment_label = ("micro_status", "micro_status_id", "snames") if table == "microfinance" else ("saccos_status", "saccos_status_id", "name")
    payment = (lookup(tables, payment_table, value(row, payment_key), "sid", payment_label) or "").strip().upper()
    payment = payment if payment in {"PAID", "UNPAID", "PENDING"} else None
    year = lookup(tables, "financial_year", value(row, "fyear_id"), "id", "fyear")
    return target, result, payment, year


def archive_sms(row, tables, users):
    return {
        "recorded_date": date(row, "trans_date"),
        "category": lookup(tables, "trans_category", value(row, "trans_id"), "id", "trans_name"),
        "description": row.get("description") or "",
        "actor_id": users.get(numeric_id(row, "user_id")),
        "amount_in": amount(row, "amount_in"), "amount_out": amount(row, "amount_out"),
        "units_in": numeric_snapshot(row, "sms_units_in"), "units_out": numeric_snapshot(row, "sms_units_out"),
        "stock_before": numeric_snapshot(row, "sms_balance_before"), "stock_after": numeric_snapshot(row, "sms_balance_after"),
    }


def numeric_snapshot(row, key):
    raw = value(row, key)
    return int(raw) if raw is not None else None


def work_record(table, row, tables, users, client_ids, target_id):
    owner = users.get(numeric_id(row, "user_id"))
    if owner is None:
        raise ImportError("Staff record references a missing user")
    requested_client = numeric_id(row, "saccos_id")
    client = requested_client if requested_client in client_ids else None
    kind = WORK[table]
    status = {"TASK": "PLANNED", "LEAVE": "SUBMITTED", "REPORT": "SUBMITTED"}[kind]
    subject = value(row, "subject")
    work_type = ""
    outcome = ""
    if kind == "TASK":
        work_type = lookup(tables, "types", value(row, "task_type_id"), "id", "tnames") or ""
        subject = work_type or "Task"
        label = (lookup(tables, "task_status", value(row, "task_status_id"), "id", "status_names") or "").lower()
        status = state(label, status)
        start, end = local_time(row,"start_date"), local_time(row,"end_date")
    elif kind == "LEAVE":
        status = state((lookup(tables, "leave_status", value(row, "leave_status_id"), "id", "sname") or "").lower(), status)
        start = end = local_time(row, "created_date")
    else:
        status = state((lookup(tables, "report_app_status", value(row, "app_status_id"), "id", "app_name") or "").lower(), status)
        work_type = lookup(tables, "report_groups", value(row, "group_id"), "id", "names") or ""
        outcome = (lookup(tables, "report_status", value(row, "report_status"), "id", "rname") or "").upper()
        subject = work_type or "Staff report"
        start, end = local_time(row,"date"), local_time(row,"end_date")
    if not start or not end:
        raise ImportError("Missing staff work dates")
    if end < start and kind == "REPORT":
        start, end = end, start
    if end < start:
        raise ImportError("Reversed staff work dates")
    return {
        "id": target_id, "kind": kind, "owner_id": owner, "client_id": client, "subject": subject or "Leave",
        "description": options(row, ("activities","reason")) or "", "start_at": start, "end_at": end,
        "work_type": work_type, "outcome": outcome, "status": status,
        "explanation": options(row, ("explanation","observation")) or "",
        "review_comment": options(row, ("comment","remarks")) or "",
        "allowance": amount(row,"allowance","0"), "amount": amount(row,"amount","0"),
        "created_by": owner, "request_key": str(uuid.uuid5(uuid.NAMESPACE_URL, f"fcms-legacy/{table}/{row['id']}")),
        "created_at": timestamp(row, "created_at") or timestamp(row, "created_date"),
    }


def state(label, fallback):
    return {
        "completed": "COMPLETED", "complete":"COMPLETED", "approved":"APPROVED",
        "rejected":"REJECTED", "cancelled":"CANCELLED", "canceled":"CANCELLED",
        "in progress":"IN_PROGRESS", "ongoing":"IN_PROGRESS", "pending": fallback,
        "not approved":"REJECTED", "denied":"REJECTED", "assigned":"PLANNED",
        "accept":"IN_PROGRESS", "decline":"CANCELLED",
    }.get(label.strip(), fallback)


def sales_record(table, row, users, target_id):
    total = amount(row, "invoice_amount")
    if total is None:
        raise ImportError("Sales document has no recorded total")
    items = []
    raw = value(row, "invoice_items")
    if raw:
        items = json.loads(raw, parse_float=Decimal, parse_int=Decimal)
        if not isinstance(items, list) or not items:
            raise ImportError("Unexpected sales document items")
        items = [{"description": item["description"], "amount": str(Decimal(str(item["amount"])))} for item in items]
    else:
        items = [{"description": value(row, "invoice_details") or "Legacy sales document", "amount": total}]
    if sum(Decimal(item["amount"]) for item in items) != Decimal(total):
        raise ImportError("Sales line totals differ from the source total")
    created_by = users.get(numeric_id(row, "created_by"))
    updated_by = users.get(numeric_id(row, "updated_by"))
    if not created_by or not updated_by:
        raise ImportError("Sales document references a missing author")
    client_type = (value(row,"client_type") or "").upper()
    method = (value(row,"payment_method") or "").upper().replace(" ", "_")
    return {
        "id": target_id, "kind": SALES[table], "client_type": client_type,
        "client_name": value(row,"client_name"), "region": value(row,"region") or "",
        "contact_name": value(row,"contact_name") or "", "phone": value(row,"phone") or "", "email": value(row,"email") or "",
        "document_number": value(row,"invoice_number"), "document_date": date(row,"invoice_date"),
        "valid_until": date(row,"valid_until"), "currency": value(row,"currency"),
        "items": items, "amount": total, "terms": value(row,"invoice_terms") or "",
        "billing_address": value(row,"billing_address") or "", "billing_city": value(row,"billing_city") or "",
        "billing_tin": value(row,"billing_tin") or "", "payment_method": method,
        "version": numeric_snapshot(row,"version") or 0, "created_by": created_by, "updated_by": updated_by,
        "created_at": timestamp(row,"created_at"), "updated_at": timestamp(row,"updated_at"),
    }


def build_seed(tables, fingerprint):
    target = defaultdict(list)
    outcomes = []
    failures = []
    users = {int(row["id"]):int(row["id"]) + 1 for row in tables.get("users", [])}
    client_ids = {numeric_id(row) for row in tables.get("saccos", [])}
    emails = set()
    for table, rows in tables.items():
        for number, row in enumerate(rows, 1):
            source_key = row.get("id") or row.get("sid") or row.get("role_id") or str(number)
            if table == "client_status_reconciliation":
                source_key = f"{row['client_type']}:{row['record_id']}"
            record = {"fingerprint": fingerprint, "source_table": table, "source_key": source_key,
                      "disposition": "excluded"}
            try:
                target_name = None
                mapped = None
                if table in CLIENTS:
                    target_name, mapped, payment, year = client_row(table, row, tables)
                    mapped["_payment_label"] = payment
                    mapped["_year_label"] = year
                    record["evidence"] = clean_evidence(row)
                elif table == "users":
                    email = value(row, "email")
                    if not email or len(email) > 100 or "@" not in email or email.lower() in emails:
                        raise ImportError("Missing or duplicate usable email")
                    emails.add(email.lower())
                    target_name = "users"
                    mapped = {"id": users[int(row["id"])], "first_name": value(row, "fname") or "",
                              "last_name":value(row, "lname") or "", "email":email,
                              "leave_email":value(row, "leave_email"),
                              "password": "!" + uuid.uuid4().hex + uuid.uuid4().hex,
                              "created_at":timestamp(row,"created_at")}
                    record["evidence"] = {k:row[k] for k in ("status_id","role_id") if k in row}
                elif table in WORK:
                    target_name = "work_items"
                    mapped = work_record(table, row, tables, users, client_ids, len(target[target_name]) + 1)
                    record["evidence"] = clean_evidence(row)
                elif table in SALES:
                    target_name = "sales_documents"
                    mapped = sales_record(table, row, users, len(target[target_name]) + 1)
                    record["evidence"] = clean_evidence(row)
                elif table == "bulk_sms":
                    data = archive_sms(row, tables, users)
                    target["legacy_finance_history"].append({**data, "fingerprint": fingerprint,
                                                             "source_table": table, "source_key": source_key})
                    record["disposition"] = "history"
                    record["evidence"] = clean_evidence(row)
                elif table in LOOKUPS:
                    record["disposition"] = "matched" if table == "financial_year" else "history"
                    record["evidence"] = clean_evidence(row)
                elif table in ARCHIVE:
                    record["disposition"] = "history"
                    if table == "user_audit":
                        record["evidence"] = {k: row[k] for k in ("id","actor_id","action","created_at") if k in row}
                    else:
                        record["evidence"] = clean_evidence(row)
                if mapped is not None:
                    record["disposition"] = "imported"
                    record["target_key"] = f"{target_name}:{mapped['id']}"
                    target[target_name].append({k: v for k, v in mapped.items() if v is not None} |
                                               {k: v for k, v in mapped.items() if k.startswith("_") or k == "entry_date"})
            except (ValueError, TypeError, KeyError, InvalidOperation) as error:
                reason = str(error) if isinstance(error, ImportError) else "Unsupported or invalid mapped value"
                failures.append({"table": table, "key": source_key, "reason": reason})
            outcomes.append(record)
    return target, outcomes, failures


CLIENT_TARGETS = {target for target, _, _ in CLIENTS.values()}
ORDER = ("users", "saccos", "amcos", "unions", "microfinance_clients", "other_clients",
         "work_items", "sales_documents", "legacy_seed_records", "legacy_finance_history")


def summary(tables, target, outcomes, failures, fingerprint):
    retained = defaultdict(lambda: defaultdict(lambda: Decimal(0)))
    totals = ("amount_in","amount_out","units_in","units_out")
    for row in target["legacy_finance_history"]:
        for name in totals:
            if row.get(name) is not None:
                retained[row["source_table"]][name] += Decimal(row[name])
    return {
        "fingerprint": fingerprint,
        "rowCount": sum(map(len,tables.values())),
        "sourceRows": {tab:len(rows) for tab,rows in sorted(tables.items())},
        "dispositions": dict(Counter(row["disposition"] for row in outcomes)),
        "targetRows": {tab:len(rows) for tab,rows in sorted(target.items())},
        "saccosUnknownJoiningDate": sum(row["entry_date"] is None for row in target["saccos"]),
        "legacyFinanceTotals": {tab: {field:str(total) for field,total in cols.items()}
                                for tab,cols in sorted(retained.items())},
        "rejections": failures,
    }


def rewrite_stage_rows(table, rows, db_columns):
    """Keep the full client evidence even when a category has no corresponding live fee column."""
    for row in rows:
        yield {k: v for k, v in row.items() if k in db_columns or k.startswith("_")}


def csv_copy(stream, rows):
    output = csv.writer(stream, lineterminator="\n")
    for row in rows:
        output.writerow([json.dumps(row, ensure_ascii=True, separators=(",",":"))])
    stream.write("\\.\n")


def psql(args, sql, *, verbose=False, input_encoding="utf-8"):
    command = [str(args.psql), "-X", "-w", "-h", "127.0.0.1", "-p", str(args.port),
               "-U", args.user, "-d", args.database, "-qAt", "-v", "ON_ERROR_STOP=1", "-f", "-"]
    environment = {**os.environ, "PGCLIENTENCODING": "UTF8", "PGCONNECT_TIMEOUT": "5"}
    result = subprocess.run(command, input=sql.encode(input_encoding), capture_output=True,
                            env=environment, check=False, timeout=180)
    if result.returncode:
        # Database errors can include fields from the dump. Send details to the operator only on request.
        if verbose:
            sys.stderr.write(result.stderr.decode("utf-8", "replace"))
        raise ImportError("PostgreSQL rejected the staged import. The transaction was not committed.")
    return result.stdout.decode("utf-8").strip()


def insert_batch(output, table, rows):
    by_columns = defaultdict(list)
    for row in rows:
        by_columns[tuple(sorted(k for k in row if not k.startswith("_")))].append(row)
    for columns, batch in by_columns.items():
        output.write("truncate pg_temp.fcms_seed_values;\ncopy pg_temp.fcms_seed_values(data) from stdin csv;\n")
        csv_copy(output,batch)
        names = ", ".join(columns)
        fields = ", ".join("r." + column for column in columns)
        output.write(f"insert into public.{table} ({names}) select {fields} "
                     f"from pg_temp.fcms_seed_values s cross join lateral "
                     f"jsonb_populate_record(null::public.{table},s.data) r;\n")


def seed_sql(fingerprint, target, outcomes, db_columns, admin_email, admin_hash):
    output = io.StringIO()
    output.write("\\set VERBOSITY terse\nbegin;\nset local search_path=public,pg_catalog;\n"
                 "select pg_advisory_xact_lock(hashtext('fcms legacy seed'));\n"
                 "create temp table fcms_seed_values(data jsonb not null) on commit drop;\n")
    output.write("do $$ begin if exists(select 1 from legacy_seed_batches) or"
                 " (select count(*) from users)<>1 or"
                 " exists(select 1 from saccos union all select 1 from amcos union all select 1 from unions"
                 " union all select 1 from microfinance_clients union all select 1 from other_clients"
                 " union all select 1 from work_items union all select 1 from sales_documents"
                 " union all select 1 from gl_journals union all select 1 from ledger_entries)"
                 " then raise exception 'Seeder requires a clean Flyway installation'; end if; end $$;\n")
    output.write(f"insert into legacy_seed_batches(fingerprint,row_count) values ('{fingerprint}',{len(outcomes)});\n")
    output.write("copy pg_temp.fcms_seed_values(data) from stdin csv;\n")
    csv_copy(output, [{"email":admin_email,"password":admin_hash}])
    output.write("update users u set email=s.data->>'email',password=s.data->>'password' "
                 "from pg_temp.fcms_seed_values s where u.email='admin@fcms.local';\n"
                 "insert into user_claims(user_id,claim) select u.id,c.name from users u cross join claims c "
                 "where u.id=1 and c.name in ('workspace.accounting','dashboard.read','accounting.read',"
                 "'accounting.report','client.read','client.export','client.write','task.read','task.read.all',"
                 "'leave.read','leave.read.all','staff-report.read','staff-report.read.all','sales.prospect.read',"
                 "'sales.invoice.read') on conflict do nothing;\n")
    target["legacy_seed_records"] = outcomes
    for table in ORDER:
        rows = list(rewrite_stage_rows(table, target.get(table, []), db_columns.get(table, ())))
        if not rows:
            continue
        if table == "users":
            output.write("truncate pg_temp.fcms_seed_values;\ncopy pg_temp.fcms_seed_values(data) from stdin csv;\n")
            csv_copy(output,rows)
            output.write(
                "insert into users(id,first_name,last_name,email,leave_email,password,status_id,role_id,created_at) "
                "select u.id,u.first_name,u.last_name,u.email,u.leave_email,u.password,"
                "(select id from account_status where lower(status_name)='inactive'),"
                "(select role_id from roles where role_name='Staff'),u.created_at "
                "from pg_temp.fcms_seed_values s cross join lateral jsonb_populate_record(null::users,s.data) u;\n")
            continue
        insert_batch(output,table,rows)
        if table in CLIENT_TARGETS:
            output.write("truncate pg_temp.fcms_seed_values;\ncopy pg_temp.fcms_seed_values(data) from stdin csv;\n")
            csv_copy(output, [{"id":r["id"],"payment":r.get("_payment_label"),"year":r.get("_year_label")} for r in rows])
            output.write("insert into financial_year(fyear) select distinct data->>'year' "
                         "from pg_temp.fcms_seed_values where data->>'year' is not null on conflict do nothing;\n")
            output.write(f"update public.{table} t set "
                         "client_status_id=(select id from client_status where name=s.data->>'payment'),"
                         "financial_year_id=(select id from financial_year where fyear=s.data->>'year') "
                         "from pg_temp.fcms_seed_values s where t.id=(s.data->>'id')::bigint;\n")
    for table in ("users", "saccos", "amcos", "unions", "microfinance_clients", "other_clients", "work_items", "sales_documents"):
        output.write("do $$ declare next_id bigint; begin "
                     f"select coalesce(max(id),0)+1 into next_id from public.{table}; "
                     f"execute format('alter sequence %s restart with %s',pg_get_serial_sequence('public.{table}','id'),next_id); "
                     "end $$;\n")
    output.write("do $$ begin if (select count(*) from legacy_seed_records) <> "
                 f"{len(outcomes)} or (select count(*) from legacy_finance_history) <> "
                 f"{len(target['legacy_finance_history'])} "
                 "then raise exception 'Legacy seed row counts do not reconcile'; end if; end $$;\n"
                 "commit;\n\\echo seeded\n")
    return output.getvalue()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--apply", action="store_true", help="Without this switch, only print a preview")
    parser.add_argument("--psql", type=Path, default=Path("psql"))
    parser.add_argument("--database")
    parser.add_argument("--port", type=int, default=5432)
    parser.add_argument("--user", default="postgres")
    parser.add_argument("--admin-email", default="admin@fcms.local")
    parser.add_argument("--verbose-database-errors", action="store_true")
    args = parser.parse_args()
    try:
        raw = args.source.read_bytes()
        fingerprint = hashlib.sha256(raw).hexdigest()
        tables = read_export(raw)
        target, outcomes, failures = build_seed(tables, fingerprint)
        report = summary(tables, target, outcomes, failures, fingerprint)
        if failures:
            print(json.dumps(report, indent=2))
            return 2
        if args.apply:
            if not re.fullmatch(r"fcms_seed_stage_[0-9]{8}(?:_[a-z0-9]+)?", args.database or ""):
                raise ImportError("The seeder can only apply to a named FCMS staging database")
            db_columns = json.loads(psql(args,
                "select json_object_agg(table_name,cols) from (select table_name, "
                "json_agg(column_name) cols from information_schema.columns where table_schema='public' "
                "and is_generated='NEVER' group by table_name) definitions;"))
            required = {"legacy_seed_batches", "legacy_seed_records", "legacy_finance_history", *ORDER}
            if not required <= db_columns.keys():
                raise ImportError("Apply the current Flyway migrations before running the seeder")
            exists_query = ("select exists (select 1 from public.legacy_seed_batches "
                            f"where fingerprint='{fingerprint}');")
            if psql(args, exists_query) == "t":
                report["applyStatus"] = "already-seeded"
            else:
                admin_hash = os.environ.get("FCMS_SEED_ADMIN_PASSWORD_HASH", "")
                if not re.fullmatch(r"\$2[aby]\$\d{2}\$[A-Za-z0-9./]{53}", admin_hash):
                    raise ImportError("Supply a new operator password as a BCrypt hash in FCMS_SEED_ADMIN_PASSWORD_HASH")
                if admin_hash == "$2a$10$rYKjlzN8caeIEpElikbNwOJ02T.1iFrYadP.bU.azTDIaxzrVZGkK":
                    raise ImportError("Use a new operator password")
                if not re.fullmatch(r"[^\s@]+@[^\s@]+", args.admin_email) or len(args.admin_email) > 100:
                    raise ImportError("The operator email is invalid")
                if any(u["email"].lower() == args.admin_email.lower() for u in target["users"]):
                    raise ImportError("The operator email conflicts with an imported identity")
                try:
                    psql(args, seed_sql(fingerprint, target, outcomes, db_columns,
                                       args.admin_email, admin_hash),
                         verbose=args.verbose_database_errors)
                    report["applyStatus"] = "seeded"
                except ImportError:
                    # A simultaneous successful importer may have won the staging database lock.
                    if psql(args, exists_query) != "t":
                        raise
                    report["applyStatus"] = "already-seeded"
        print(json.dumps(report, indent=2))
        return 0
    except (ImportError, OSError, subprocess.SubprocessError, UnicodeError) as error:
        if isinstance(error, ImportError):
            print(str(error), file=sys.stderr)
        else:
            print(f"Import command failed ({type(error).__name__})", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
