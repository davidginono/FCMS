package com.foresight.fcms.client.service;

import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.client.dto.ClientProfileForm;
import com.foresight.fcms.client.dto.ClientRegisterQuery;
import com.foresight.fcms.client.saccos.service.SaccosStorageService;
import com.foresight.fcms.shared.dto.RegisterPage;
import com.foresight.fcms.shared.validation.FieldValidationException;
import jakarta.validation.Valid;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.multipart.MultipartFile;

@Service
@Validated
public class ClientProfileService {
    private static final int MAX_EXPORT_ROWS = 5_000;

    public static final class ExportLimitExceeded extends IllegalArgumentException {}
    public record Category(String slug, String table, String nameColumn, String prefix,String title) {
        public Category(String slug,String table,String nameColumn,String prefix) {this(slug,table,nameColumn,prefix,"");}
        public String route() { return "/clients/" + slug; }
        public String number(long id) { return prefix + "-" + id; }
    }

    private static final Map<String, Category> CATEGORIES = Map.of(
            "saccos", new Category("saccos", "saccos", "saccos_name", "SAC"),
            "amcos", new Category("amcos", "amcos", "client_name", "AMC"),
            "unions", new Category("unions", "unions", "client_name", "UNI"),
            "microfinance", new Category("microfinance", "microfinance_clients", "client_name", "MFI"),
            "others", new Category("others", "other_clients", "client_name", "OTH"));

    public record Profile(long id, String number, String name, LocalDate entryDate, String region,
            Integer memberCount, String contactName, String phone, String email, String contractStatus,
            boolean attached,String operationalStatus,long version,Map<String,String> values) {
        public Profile(long id,String number,String name,LocalDate entryDate,String region,Integer memberCount,String contactName,
                String phone,String email,String contractStatus,boolean attached,String operationalStatus,long version) {
            this(id,number,name,entryDate,region,memberCount,contactName,phone,email,contractStatus,attached,operationalStatus,version,Map.of());
        }
    }

    public record Saved(long id, Long financialYearId) {}

    private final com.foresight.fcms.catalog.CatalogService catalog;
    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;
    private final SaccosStorageService storage;
    private final TransactionTemplate writes;

    public ClientProfileService(JdbcTemplate db, AccessService access, AuditService audit,
            SaccosStorageService storage, TransactionTemplate writes, com.foresight.fcms.catalog.CatalogService catalog) {
        this.catalog=catalog;
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.storage = storage;
        this.writes = writes;
    }

    public static Category category(String slug) {
        var category = CATEGORIES.get(slug);
        if (category == null) throw new IllegalArgumentException("error.invalid");
        return category;
    }

    public Category resolve(String slug) {
        var type=catalog.type(slug);
        var legacy=CATEGORIES.get(type.slug());
        if(legacy!=null) return new Category(type.slug(),legacy.table(),legacy.nameColumn(),
                type.prefix(),type.label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        return new Category(type.slug(),"fcms_clients","client_name",type.prefix(),type.label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
    }
    private static String scope(Category category) {
        return category.table().equals("fcms_clients") ? "type_slug=?" : "?::text is not null";
    }
    public List<com.foresight.fcms.catalog.CatalogService.Field> profileFields(String slug) {
        var type=catalog.type(slug);
        return catalog.fields(type.id(),"CLIENT",type.revision());
    }
    public List<com.foresight.fcms.catalog.CatalogService.Field> recordedFields(String slug,long id) {
        access.require("client.read");
        var type=catalog.type(slug);
        long revision=db.query("select revision from fcms_client_attributes where client_key=? and type_id=?",
                (r,n)->r.getLong(1),slug+":"+id,type.id()).stream().findFirst().orElse(type.revision());
        return catalog.fields(type.id(),"CLIENT",revision);
    }
    public Map<String,String> attributes(String slug,long id) {
        access.require("client.read");
        return db.query("select field_values::text from fcms_client_attributes where client_key=?",
            (r,n)->catalog.decode(r.getString(1)),slug+":"+id).stream().findFirst().orElse(Map.of());
    }
    private record ProfileFields(com.foresight.fcms.catalog.CatalogService.Definition type,
            List<com.foresight.fcms.catalog.CatalogService.Field> fields) {}
    private ProfileFields captureFields(String slug) {
        var type=catalog.forCapture(catalog.type(slug).id());
        if(!type.active()) throw new FieldValidationException("error.invalid","revision");
        return new ProfileFields(type,catalog.fields(type.id(),"CLIENT",type.revision()));
    }
    private void attributes(String slug,long id,ClientProfileForm form,ProfileFields configuration) {
        var type=configuration.type();
        if(form.getRevision()!=type.revision() && (form.getRevision()!=0 || !configuration.fields().isEmpty()))
            throw new OptimisticLockingFailureException("stale");
        String values=catalog.validatedValues(configuration.fields(),form.getValues());
        db.update("""
            insert into fcms_client_attributes(client_key,type_id,revision,field_values) values (?,?,?,?::jsonb)
            on conflict(client_key) do update set revision=excluded.revision,
            field_values=(fcms_client_attributes.field_values-array(select id::text from fcms_catalog_fields
                      where catalog_id=excluded.type_id and scope='CLIENT' and retired is null))||excluded.field_values
            """,slug+":"+id,type.id(),type.revision(),values);
    }

    @Transactional(readOnly = true)
    public RegisterPage<Profile> list(String slug, ClientRegisterQuery query, Long year, Long paymentStatus) {
        access.require("client.read");
        return RegisterPage.of(rows(slug, query, year, paymentStatus, query.getSize() + 1,
                query.offset()), query);
    }

    @Transactional(readOnly = true)
    public List<Profile> export(String slug, ClientRegisterQuery query, Long year, Long paymentStatus) {
        var actor = access.require("client.read");
        actor.require("client.export");
        var profiles = rows(slug, query, year, paymentStatus, MAX_EXPORT_ROWS + 1, 0);
        if (profiles.size() > MAX_EXPORT_ROWS) throw new ExportLimitExceeded();
        return List.copyOf(profiles);
    }

    private List<Profile> rows(String slug, ClientRegisterQuery query, Long year, Long paymentStatus,
            int limit, long offset) {
        var category = resolve(slug);
        if (slug.equals("others")) year = null;
        var search = query.pattern();
        var order = query.order(Map.of("name", "name", "entryDate", "entry_date",
                "region", "region", "contract", "contract_status", "memberCount", "member_count",
                "contacts", "coalesce(contact_name,contact_phone,contact_email)", "number", "id"));
        if(query.getSort()!=null && query.getSort().startsWith("field_")) {
            var type=catalog.type(slug);
            for(var f:catalog.fields(type.id(),"CLIENT",type.revision())) {
                if(!query.getSort().equals("field_"+f.id())) continue;
                var dataType=switch(f.type()) { case "INTEGER","DECIMAL"->"numeric";case "DATE"->"date";default->"text";};
                order="(field_values->>'"+f.id()+"')::"+dataType+" "+query.getDirection()+" nulls last,id "+query.getDirection();
            }
        }
        if ("entryDate".equals(query.getSort()))
            order = "entry_date " + query.getDirection() + " nulls last, id " + query.getDirection();
        String matching = selection(category)
                + " where "+scope(category)+" and (?::bigint is null or financial_year_id=?)"
                + " and (?::bigint is null or client_status_id=?)"
                + " and position(lower(?) in lower(coalesce(region,'')))>0"
                + " and lower(concat_ws(' ', " + category.nameColumn()
                + ",region,contact_name,contact_phone,contact_email,?||'-'||id)) like ? escape '!'";
        return db.query("select * from (select distinct on (coalesce(canonical_client_id,id)) *"
                        + " from (" + matching + ") matches order by coalesce(canonical_client_id,id), id desc) profiles"
                        + " order by " + order + " limit ? offset ?",
                (rs, index) -> row(category, rs), slug,slug, year, year, paymentStatus, paymentStatus,
                query.getRegion(), category.prefix(), search, limit, offset);
    }

    @Transactional(readOnly = true)
    public Profile find(String slug, long id) {
        access.require("client.read");
        var category = resolve(slug);
        return db.query(selection(category) + " where id=? and "+scope(category), (rs, index) -> row(category, rs), slug,id,slug)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("error.missing"));
    }

    public Saved save(String slug, Long id, @Valid ClientProfileForm form, MultipartFile upload) {
        access.require("client.read");
        access.require("client.write");
        var category = resolve(slug);
        if (form.getEntryDate() == null && (id == null || !slug.equals("saccos")))
            throw new FieldValidationException("NotNull", "entryDate");
        if (id == null && (form.getContractStatus() == null || form.getContractStatus().isBlank()))
            throw new FieldValidationException("NotBlank", "contractStatus");
        String stored = storage.storeContract(upload);
        var registered = new AtomicBoolean();
        try {
            return writes.execute(transaction -> {
                storage.discardOnRollback(stored);
                registered.set(true);
                long actor = access.require("client.write").id();
                if (id == null) {
                    form.setOperationalStatus("ACTIVE");
                    Long year = slug.equals("others") ? null : db.queryForList(
                            "select id from financial_year where fyear=?", Long.class,
                            Integer.toString(form.getEntryDate().getYear())).stream().findFirst().orElse(null);
                    long created = insert(category, form, stored, year,captureFields(slug));
                    audit.record(actor, "client.create", category.table(), created, "Client profile created");
                    return new Saved(created,year);
                }
                boolean missingDate = form.getEntryDate() == null;
                String legacyDate = slug.equals("saccos")
                        ? " legacy_joining_date_unknown=" + missingDate + "," : "";
                int updated = db.update("update " + category.table() + " set " + category.nameColumn()
                                + "=?,entry_date=?,region=?,member_count=?,contact_name=?,contact_phone=?,"
                                + " contact_email=?,contract_status=?,operational_status=?,version=version+1,"
                                + legacyDate
                                + " updated_at=current_timestamp where id=? and version=? and "+scope(category)
                                + (missingDate ? " and legacy_joining_date_unknown" : ""),
                        form.getName().trim(), form.getEntryDate(), form.getRegion().trim(), form.getMemberCount(),
                        optional(form.getContactName()), optional(form.getContactPhone()), optional(form.getContactEmail()),
                        optional(form.getContractStatus()), form.getOperationalStatus(), id, form.getVersion(),slug);
                if (updated == 0 && form.getEntryDate() == null && db.queryForObject(
                        "select exists (select 1 from saccos where id=? and version=? and entry_date is not null)",
                        Boolean.class, id, form.getVersion()))
                    throw new FieldValidationException("NotNull", "entryDate");
                if (updated != 1) throw new OptimisticLockingFailureException("stale");
                attributes(slug,id,form,captureFields(slug));
                audit.record(actor, "client.update", category.table(), id, "Client profile updated");
                return new Saved(id,null);
            });
        } catch (RuntimeException failure) {
            if (!registered.get()) storage.discardUncommitted(stored);
            throw failure;
        }
    }

    public record ImportProfile(@Valid ClientProfileForm form,Long year) {}

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public List<Long> importProfiles(String slug,List<@Valid ImportProfile> rows) {
        access.require("client.read");
        access.require("client.import");
        var actor=access.require("client.write");
        if(rows.isEmpty() || rows.size()>ClientExcelParser.MAX_ROWS) throw new IllegalArgumentException("import.error.limit");
        var category=resolve(slug);
        var fields=captureFields(slug);
        var ids=new java.util.ArrayList<Long>(rows.size());
        for(var row:rows) {
            if(row.form().getEntryDate()==null) throw new FieldValidationException("NotNull","entryDate");
            long id=insert(category,row.form(),null,row.year(),fields);
            audit.record(actor.id(),"client.create",category.table(),id,"Client profile imported");
            ids.add(id);
        }
        return List.copyOf(ids);
    }

    private long insert(Category category, ClientProfileForm form, String stored, Long year,ProfileFields fields) {
        boolean custom=category.table().equals("fcms_clients");
        var args=new java.util.ArrayList<Object>(java.util.Arrays.asList(form.getName().trim(),
                form.getEntryDate(),form.getRegion().trim(),form.getMemberCount(),optional(form.getContactName()),
                optional(form.getContactPhone()),optional(form.getContactEmail()),form.getContractStatus(),stored,year,form.getOperationalStatus()));
        if(custom) args.add(category.slug());
        long id=db.queryForObject("insert into "+category.table()+" ("+category.nameColumn()
                +",entry_date,region,member_count,contact_name,contact_phone,contact_email,contract_status,contract_file,financial_year_id,operational_status,client_status_id"
                +(custom?",type_slug":"")+") values (?,?,?,?,?,?,?,?,?,?,?,3"+(custom?",?":"")+") returning id",Long.class,args.toArray());
        attributes(category.slug(),id,form,fields);
        return id;
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String selection(Category category) {
        return "select id," + category.nameColumn() + " as name,entry_date,region,member_count,contact_name,"
                + " contact_phone,contact_email,contract_status,nullif(btrim(contract_file),'') is not null as attached,"
                + " operational_status,version,canonical_client_id,coalesce(attrs.field_values,'{}'::jsonb) field_values from " + category.table()
                +" p left join fcms_client_attributes attrs on attrs.client_key=?||':'||p.id";
    }

    private Profile row(Category category, ResultSet rs) throws SQLException {
        long id = rs.getLong("id");
        return new Profile(id, category.number(id), rs.getString("name"), rs.getObject("entry_date", LocalDate.class),
                rs.getString("region"), rs.getObject("member_count", Integer.class), rs.getString("contact_name"),
                rs.getString("contact_phone"), rs.getString("contact_email"), rs.getString("contract_status"),
                rs.getBoolean("attached"), rs.getString("operational_status"),rs.getLong("version"),catalog.decode(rs.getString("field_values")));
    }
}
