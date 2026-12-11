package com.foresight.fcms.client.service;
import com.foresight.fcms.client.saccos.service.SaccosService;
import com.foresight.fcms.client.category.model.ClientCategory;

import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.*;
import com.foresight.fcms.client.saccos.dto.*;
import com.foresight.fcms.shared.dto.*;
import com.foresight.fcms.shared.view.ApplicationTimestamps;
import com.foresight.fcms.upload.UploadInspectionService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;

/** Private bounded upload snapshots and one atomic, idempotent canonical creation command. */
@Service
public class ClientImportService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final SaccosService saccos;
    private final com.foresight.fcms.catalog.CatalogService catalog;
    private final ClientExcelParser excel;
    private final ClientProfileService profiles;
    private final UploadInspectionService inspections;
    private final AuthRateLimitService limits;
    private final AuditService audit;
    private final TransactionTemplate writes;
    private final Semaphore uploads = new Semaphore(2);
    private final JsonMapper json = new JsonMapper();

    public ClientImportService(
            JdbcTemplate db,
            AccessService access,
            SaccosService saccos,
            ClientExcelParser excel, ClientProfileService profiles, com.foresight.fcms.catalog.CatalogService catalog,
            UploadInspectionService inspections,
            AuthRateLimitService limits,
            AuditService audit,
            org.springframework.transaction.PlatformTransactionManager transactions) {
        this.db = db;
        this.access = access;
        this.saccos = saccos;
        this.catalog=catalog;this.excel = excel;this.profiles=profiles;
        this.inspections = inspections;
        this.limits = limits;
        this.audit = audit;
        this.writes = new TransactionTemplate(transactions);
        this.writes.setTimeout(10);
    }

    public record PreparedRow(
            SaccosImportRow row, Long yearId, long statusId, String yearLabel, String statusCode,Long revision) {}

    public record Fact(String label, String value) {}

    public record Row(
            int line,
            String name,
            String region,
            String year,
            String status,
            BigDecimal annualFee,
            BigDecimal paid,
            Long clientId,
            List<Fact> facts) {}

    public record Preview(
            UUID token,
            String state,
            boolean importable,
            int rowCount,
            BigDecimal annualFee,
            BigDecimal paid,
            Instant expiresAt,
            RegisterPage<Row> records) {}

    public record Column(String header, String label, boolean required, String format) {}

    public record Draft(
            long id,
            UUID token,
            int rows,
            BigDecimal annualFee,
            BigDecimal paid,
            Instant createdAt) {}

    private record Batch(
            long id,
            UUID token,
            String digest,
            String state,
            int count,
            String payload,
            BigDecimal annualFee,
            BigDecimal paid,
            Instant expiresAt) {}

    private List<ClientExcelParser.Column> schema(String category) {
        var type=catalog.type(category);
        return schema(category,type,type.revision());
    }
    private List<ClientExcelParser.Column> schema(String category,com.foresight.fcms.catalog.CatalogService.Definition type,long revision) {
        var result=new ArrayList<>(excel.columns(category));
        for(var field:catalog.fields(type.id(),"CLIENT",revision)) {
            String header=field.nameEn()+" ["+field.id()+"]";
            result.add(new ClientExcelParser.Column("field_"+field.id(),header,field.nameEn(),field.required(),
                    field.type().equals("DATE")?"YYYY-MM-DD":field.type().equals("CHOICE")?String.join(" / ",field.choices()):field.type()));
        }
        return List.copyOf(result);
    }


    private AccessService.Actor actor() {
        var a = access.require("client.import");
        a.require("client.read");
        a.require("client.write");
        return a;
    }

    public void formAccess() {
        actor();
    }

    @Transactional(readOnly = true)
    public List<Draft> drafts(String category) {
        var a = actor();
        return db.query(
                "select id,token,row_count,total_annual_fee,total_paid,created_at from"
                        + " client_import_batches where category=? and owner_id=? and state='DRAFT' and"
                        + " expires_at>current_timestamp order by created_at desc,id desc limit 10",
                (r, n) ->
                        new Draft(
                                r.getLong(1),
                                r.getObject(2, UUID.class),
                                r.getInt(3),
                                r.getBigDecimal(4),
                                r.getBigDecimal(5),
                                r.getTimestamp(6).toInstant()),
                category,a.id());
    }

    public byte[] template(String category) {
        actor();
        return excel.template(schema(category));
    }

    public List<Column> columns(String category) {
        return schema(category).stream().map(c -> new Column(c.header(),c.label(),c.required(),c.format())).toList();
    }

    /**
     * Scanner and parser run before opening a write transaction; the original file is not stored.
     */
    public UUID stage(String category, MultipartFile file, UUID requestKey) {
        var a = actor();
        if (requestKey == null) throw new IllegalArgumentException("error.invalid");
        if (!limits.allow("saccos-import:" + a.id(), 20))
            throw new IllegalArgumentException("import.error.rate");
        if (file == null
                || file.isEmpty()
                || file.getSize() > ClientExcelParser.MAX_BYTES
                || file.getOriginalFilename() == null
                || !file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(".xlsx")
                || file.getContentType() != null
                        && !Set.of(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "application/octet-stream")
                                .contains(file.getContentType().toLowerCase(Locale.ROOT)))
            throw new IllegalArgumentException("import.error.file");
        if (!uploads.tryAcquire()) throw new IllegalArgumentException("error.uploadBusy");
        try {
            byte[] bytes;
            try (var input = file.getInputStream()) {
                bytes = input.readNBytes(ClientExcelParser.MAX_BYTES + 1);
            }
            if (bytes.length == 0 || bytes.length > ClientExcelParser.MAX_BYTES)
                throw new IllegalArgumentException("import.error.file");
            inspections.inspect(bytes);
            var rows = prepare(category,excel.parse(schema(category),bytes));
            String digest =
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            String payload = json.writeValueAsString(rows);
            var forms = rows.stream().map(row -> form(row)).toList();
            BigDecimal annual =
                    forms.stream()
                            .map(SaccosForm::getAnnualFee)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal paid =
                    forms.stream()
                            .map(SaccosForm::getAmount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
            return writes.execute(tx -> {
                var owner = actor();
                if (owner.id() != a.id())
                    throw new org.springframework.security.access.AccessDeniedException(
                            "Access denied");
                // Serialize this owner's draft quota and upload request keys, including the first
                // batch.
                db.query(
                        "select pg_advisory_xact_lock(hashtextextended(?,0))",
                        (r, n) -> 0,
                        "fcms.saccos-import:" + owner.id());
                int expired =
                        db.update(
                                "update client_import_batches set"
                                    + " state='EXPIRED',payload='[]'::jsonb where owner_id=? and"
                                    + " state='DRAFT' and expires_at<=current_timestamp",
                                owner.id());
                if (expired > 0)
                    audit.record(
                            owner.id(),
                            "client.import.expire",
                            "client_import_batches",
                            null,
                            "Expired drafts=" + expired);
                var previous =
                        db.query(
                                "select token,digest,category from client_import_batches where owner_id=?"
                                        + " and request_key=?",
                                (r, n) ->
                                        Map.of("token",r.getObject("token", UUID.class),"digest",r.getString("digest"),"category",r.getString("category")),
                                owner.id(),
                                requestKey);
                if (!previous.isEmpty()) {
                    if (!previous.getFirst().get("digest").equals(digest) || !previous.getFirst().get("category").equals(category))
                        throw new IllegalArgumentException("import.error.request");
                    return (UUID)previous.getFirst().get("token");
                }
                if (db.queryForObject(
                                "select count(*) from client_import_batches where owner_id=? and"
                                        + " state='DRAFT'",
                                Integer.class,
                                owner.id())
                        >= 10) throw new IllegalArgumentException("import.error.drafts");
                UUID token = UUID.randomUUID();
                long id =
                        db.queryForObject(
                                "insert into"
                                    + " client_import_batches(category,token,owner_id,request_key,digest,row_count,payload,total_annual_fee,total_paid)"
                                    + " values (?,?,?,?,?,?,?::jsonb,?,?) returning id",
                                Long.class,
                                category,token,
                                owner.id(),
                                requestKey,
                                digest,
                                rows.size(),
                                payload,
                                annual,
                                paid);
                audit.record(
                        owner.id(),
                        "client.import.preview",
                        "client_import_batches",
                        id,
                        "Rows=" + rows.size() + "; SHA256=" + digest);
                return token;
            });
        } catch (java.io.IOException | NoSuchAlgorithmException e) {
            throw new IllegalArgumentException("error.uploadUnavailable");
        } finally {
            uploads.release();
        }
    }

    private List<PreparedRow> prepare(String category,List<SaccosImportRow> rows) {
        var type=catalog.type(category);var fields=catalog.fields(type.id(),"CLIENT",type.revision());
        var years=new HashSet<String>();var statuses=new HashSet<String>();
        for(var row:rows){if(!category.equals("others"))years.add(row.values().get("financialYear"));statuses.add("PENDING");}
        var refs=saccos.importReferences(Set.of(),years,Set.of(),statuses);
        var result=new ArrayList<PreparedRow>();
        for(var row:rows) {
            Long year=category.equals("others")?null:refs.years().entrySet().stream().filter(e->e.getValue().equals(row.values().get("financialYear"))).map(Map.Entry::getKey).findFirst().orElse(null);
            Long status=refs.statuses().entrySet().stream().filter(e->e.getValue().equalsIgnoreCase("PENDING")).map(Map.Entry::getKey).findFirst().orElse(null);
            if(!category.equals("others")&&year==null)throw new SaccosImportFailure("import.error.reference",row.line(),"Financial_year");
            if(status==null)throw new SaccosImportFailure("import.error.reference",row.line(),"Payment_status");
            try { catalog.validatedValues(fields,excel.profileForm(row).getValues()); }
            catch(com.foresight.fcms.shared.validation.FieldValidationException error) {
                var key=error.fields().getFirst();
                var label=fields.stream().filter(f->key.equals("values["+f.id()+"]")).map(f->f.nameEn()).findFirst().orElse(key);
                throw new SaccosImportFailure("import.error.value",row.line(),label);
            }
            result.add(new PreparedRow(row,year,status,year==null?"":refs.years().get(year),refs.statuses().get(status).toUpperCase(Locale.ROOT),type.revision()));
        }
        return List.copyOf(result);
    }

    private SaccosForm form(PreparedRow row) {
        // The snapshot's common totals do not depend on any category-specific persistence model.
        var f=new SaccosForm();f.setSaccosName(row.row().values().get("saccosName"));f.setRegion(row.row().values().get("region"));
        f.setAnnualFee(new BigDecimal(row.row().values().getOrDefault("annualFee","").isBlank()?"0":row.row().values().get("annualFee")));
        f.setAmount(new BigDecimal(row.row().values().getOrDefault("amount","").isBlank()?"0":row.row().values().get("amount")));return f;
    }

    private List<PreparedRow> payload(Batch b) {
        if (!Set.of("DRAFT", "COMMITTED").contains(b.state())) return List.of();
        try {
            var rows = List.of(json.readValue(b.payload(), PreparedRow[].class));
            if (rows.size() != b.count() || rows.size() > 100) throw new IllegalArgumentException();
            return rows;
        } catch (RuntimeException corrupt) {
            throw new IllegalArgumentException("import.error.unavailable");
        }
    }

    private Batch owned(String category,UUID token, long owner, boolean lock) {
        return db
                .query(
                        "select * from client_import_batches where category=? and token=? and owner_id=?"
                                + (lock ? " for update" : ""),
                        (r, n) ->
                                new Batch(
                                        r.getLong("id"),
                                        r.getObject("token", UUID.class),
                                        r.getString("digest"),
                                        r.getString("state"),
                                        r.getInt("row_count"),
                                        r.getString("payload"),
                                        r.getBigDecimal("total_annual_fee"),
                                        r.getBigDecimal("total_paid"),
                                        r.getTimestamp("expires_at").toInstant()),
                        category,token,
                        owner)
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("error.missing"));
    }

    @Transactional(readOnly = true)
    public Preview preview(String category,UUID token, RegisterQuery query) {
        var a = actor();
        var b = owned(category,token, a.id(), false);
        var prepared = payload(b);
        var ids = new HashMap<Integer, Long>();
        if (b.state().equals("COMMITTED"))
            db.query(
                    "select i.ordinal,i.client_id from client_import_clients i"
                            + " join client_profile_directory s on s.client_key=i.category||':'||i.client_id"
                            + " where i.batch_id=? order by i.ordinal limit 100",
                    (org.springframework.jdbc.core.RowCallbackHandler)
                            r -> ids.put(r.getInt(1), r.getLong(2)),
                    b.id());
        int start = (int) Math.min(prepared.size(), query.offset()),
                end = Math.min(prepared.size(), start + query.getSize() + 1);
        var definition=catalog.type(category);
        var revision=prepared.isEmpty()?null:prepared.getFirst().revision();
        var columns=schema(category,definition,revision==null?definition.revision():revision);
        var rows = new ArrayList<Row>();
        for (int i = start; i < end; i++) {
            var r = prepared.get(i);
            var f = form(r);
            var facts = new ArrayList<Fact>();
            for (var c : columns)
                if (!Set.of(
                                "saccosName",
                                "region",
                                "financialYear",
                                "paymentStatus",
                                "annualFee",
                                "amount")
                        .contains(c.key())) {
                    String value = r.row().values().getOrDefault(c.key(), "");
                    if (c.key().endsWith("Date") || c.key().equals("datePaid"))
                        value =
                                value.isBlank()
                                        ? ""
                                        : ApplicationTimestamps.date(
                                                java.time.LocalDate.parse(value));
                    else if(c.format().equals("0.00"))
                        value =
                                value.isBlank()
                                        ? "0.00"
                                        : new BigDecimal(value).setScale(2).toPlainString();
                    facts.add(new Fact(c.label(), value));
                }
            rows.add(
                    new Row(
                            r.row().line(),
                            f.getSaccosName(),
                            f.getRegion(),
                            r.yearLabel(),
                            r.statusCode(),
                            f.getAnnualFee(),
                            f.getAmount(),
                            ids.get(i + 1),
                            List.copyOf(facts)));
        }
        boolean live = b.state().equals("DRAFT") && b.expiresAt().isAfter(Instant.now());
        return new Preview(
                b.token(),
                !live && b.state().equals("DRAFT") ? "EXPIRED" : b.state(),
                live,
                b.count(),
                b.annualFee(),
                b.paid(),
                b.expiresAt(),
                RegisterPage.of(rows, query));
    }

    @Transactional(timeout = 20)
    public boolean commit(String category,UUID token) {
        var a = actor();
        var b = owned(category,token, a.id(), true);
        if (b.state().equals("COMMITTED")) return true;
        if (!b.state().equals("DRAFT")) throw new IllegalArgumentException("import.error.closed");
        if (!b.expiresAt().isAfter(Instant.now())) {
            db.update(
                    "update client_import_batches set state='EXPIRED',payload='[]'::jsonb where"
                            + " id=?",
                    b.id());
            audit.record(
                    a.id(),
                    "client.import.expire",
                    "client_import_batches",
                    b.id(),
                    "Expired before import");
            return false;
        }
        var rows = payload(b);
        var refs =
                saccos.lockImportReferences(
                        rows.stream()
                                .map(PreparedRow::yearId).filter(Objects::nonNull)
                                .collect(java.util.stream.Collectors.toSet()),
                        rows.stream()
                                .map(PreparedRow::statusId)
                                .collect(java.util.stream.Collectors.toSet()));
        for (var row : rows)
            if ((!category.equals("others") && !row.yearLabel().equals(refs.years().get(row.yearId())))
                    || !row.statusCode().equalsIgnoreCase(refs.statuses().get(row.statusId())))
                throw new IllegalArgumentException("import.error.changed");
        var forms = rows.stream().map(row -> form(row)).toList();
        if (forms.stream()
                                .map(SaccosForm::getAnnualFee)
                                .reduce(BigDecimal.ZERO, BigDecimal::add)
                                .compareTo(b.annualFee())
                        != 0
                || forms.stream()
                                .map(SaccosForm::getAmount)
                                .reduce(BigDecimal.ZERO, BigDecimal::add)
                                .compareTo(b.paid())
                        != 0) throw new IllegalArgumentException("import.error.changed");
        var allowed = schema(category).stream().map(ClientExcelParser.Column::key).collect(java.util.stream.Collectors.toSet());
        if (rows.stream().anyMatch(row -> !allowed.containsAll(row.row().values().keySet())))
            throw new IllegalArgumentException("import.error.changed");
        var definition=catalog.type(category);
        var imports = rows.stream().map(row -> {
            if(row.revision()!=null && row.revision()!=definition.revision()) throw new IllegalArgumentException("import.error.changed");
            var form=excel.profileForm(row.row());form.setRevision(definition.revision());
            return new ClientProfileService.ImportProfile(form,row.yearId());
        }).toList();
        var ids=profiles.importProfiles(category,imports);
        for (int i = 0; i < ids.size(); i++)
            db.update(
                    "insert into client_import_clients(batch_id,ordinal,category,client_id) values (?,?,?,?)",
                    b.id(),
                    i + 1,category,
                    ids.get(i));
        db.update(
                "update client_import_batches set state='COMMITTED',committed_at=current_timestamp"
                        + " where id=?",
                b.id());
        audit.record(
                a.id(),
                "client.import.commit",
                "client_import_batches",
                b.id(),
                "Clients=" + ids.size() + "; SHA256=" + b.digest());
        return true;
    }

    @Transactional(readOnly=true)
    public String committedRegister(String category,UUID token) {
        var batch=owned(category,token,actor().id(),false);
        if(!batch.state().equals("COMMITTED"))throw new IllegalArgumentException("import.error.closed");
        var rows=payload(batch);
        return "/clients/"+category+(category.equals("others")?"":"?financialYearId="+rows.getFirst().yearId());
    }

    @Transactional(timeout = 10)
    public void discard(String category,UUID token) {
        var a = actor();
        var b = owned(category,token, a.id(), true);
        if (Set.of("CANCELLED", "EXPIRED").contains(b.state())) return;
        if (!b.state().equals("DRAFT")) throw new IllegalArgumentException("import.error.closed");
        db.update(
                "update client_import_batches set state='CANCELLED',payload='[]'::jsonb where id=?",
                b.id());
        audit.record(
                a.id(),
                "client.import.discard",
                "client_import_batches",
                b.id(),
                "Draft discarded");
    }
}
