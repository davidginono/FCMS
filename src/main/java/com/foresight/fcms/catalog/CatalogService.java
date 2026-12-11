package com.foresight.fcms.catalog;

import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.dto.RegisterPage;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly=true)
public class CatalogService {
    public record Definition(long id,String kind,String nameEn,String nameSw,String slug,String prefix,
            boolean active,long revision) {
        public String label(Locale locale) { return "sw".equals(locale.getLanguage()) ? nameSw : nameEn; }
    }
    public record Field(long id,String scope,String nameEn,String nameSw,String type,boolean required,List<String> choices) {
        public String label(Locale locale) { return "sw".equals(locale.getLanguage()) ? nameSw : nameEn; }
    }
    public record Option(long id,String name) {}
    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;
    private final com.foresight.fcms.accounting.service.ActivityTransactionService accounting;
    private final com.foresight.fcms.accounting.service.AccountingService accounts;
    private final JsonMapper json=JsonMapper.builder().build();
    private static final RowMapper<Definition> DEFINITION=(r,i)->new Definition(r.getLong("id"),r.getString("kind"),
            r.getString("name_en"),r.getString("name_sw"),r.getString("slug"),r.getString("prefix"),r.getBoolean("active"),r.getLong("revision"));
    public CatalogService(JdbcTemplate db,AccessService access,AuditService audit,
            com.foresight.fcms.accounting.service.ActivityTransactionService accounting,
            com.foresight.fcms.accounting.service.AccountingService accounts) {
        this.db=db; this.access=access; this.audit=audit; this.accounting=accounting; this.accounts=accounts;
    }
    private void readAccess() {
        var a=access.current();
        if(!a.has("catalog.manage") && !a.has("accounting.setup") && !a.has("client.lookup")) a.require("client.read");
    }
    private Definition load(long id,boolean lock) {
        return db.query("select * from fcms_catalog where id=?"+(lock?" for update":""),DEFINITION,id)
                .stream().findFirst().orElseThrow(()->new IllegalArgumentException("error.missing"));
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Definition forCapture(long id) {
        readAccess();
        return db.query("select * from fcms_catalog where id=? for share",DEFINITION,id).stream()
                .findFirst().orElseThrow(()->new IllegalArgumentException("error.missing"));
    }
    public Definition get(long id) { readAccess(); return load(id,false); }
    public Definition type(String slug) {
        readAccess();
        return db.query("select * from fcms_catalog where kind='TYPE' and slug=?",DEFINITION,slug)
                .stream().findFirst().orElseThrow(()->new IllegalArgumentException("error.missing"));
    }
    public RegisterPage<Definition> list(String kind,RegisterQuery q,Locale locale) {
        readAccess();
        String nameColumn = "SERVICE".equals(kind) && "sw".equals(locale.getLanguage()) ? "name_sw" : "name_en";
        return RegisterPage.of(db.query("select * from fcms_catalog where kind=? and (lower(name_en) like ? escape '!' or lower(name_sw) like ? escape '!') order by "
                +q.order(Map.of("name",nameColumn,"nameSw","name_sw","active","active","prefix","prefix"))+" limit ? offset ?",
                DEFINITION,kind,q.pattern(),q.pattern(),q.getSize()+1,q.offset()),q);
    }
    public Map<String,String> salesTypes(boolean invoice,Locale locale) {
        access.require(invoice?"sales.invoice.read":"sales.prospect.read");
        var types=new java.util.LinkedHashMap<String,String>();
        db.query("select slug,name_en,name_sw from fcms_catalog where kind='TYPE' order by id limit 200",
          (org.springframework.jdbc.core.RowCallbackHandler) r->{
            String slug=r.getString(1);
            if(!invoice && !Set.of("amcos","unions","saccos").contains(slug)) return;
            String code=switch(slug) {case "unions"->"UNION";case "others"->"OTHER";default->slug.startsWith("type-")?slug:slug.toUpperCase(Locale.ROOT);};
            types.put(code,r.getString(locale.getLanguage().equals("sw")?3:2));
          });
        return types;
    }
    public List<Definition> types() {
        readAccess();
        return db.query("select * from fcms_catalog where kind='TYPE' order by name_en limit 201",DEFINITION);
    }
    public List<Long> eligible(long id) {
        readAccess(); return db.queryForList("select type_id from fcms_service_types where service_id=? order by type_id limit 200",Long.class,id);
    }
    public Optional<Option> primaryActivity(long id) {
        readAccess();
        return db.query("select a.id,a.name from gl_activities a join fcms_service_activities s on s.activity_id=a.id where s.service_id=? and s.primary_activity",
                (r,i)->new Option(r.getLong(1),r.getString(2)),id).stream().findFirst();
    }
    public record ClientBalance(String key,String client,String code,String account,BigDecimal billed,
            BigDecimal received,BigDecimal closing,BigDecimal costs) {}
    public RegisterPage<ClientBalance> ledger(long service,RegisterQuery query) {
        access.require("accounting.read");
        access.require("accounting.report");
        access.require("client.read");
        var order=query.order(Map.of("client","client","account","account","billed","billed","received","received","closing","closing","costs","costs"));
        return RegisterPage.of(db.query("""
            with totals as (
              select m.client_key,case when m.operation in ('CHARGE','COST') then m.debit_account_id else m.credit_account_id end account_id,
                sum(case when operation='CHARGE' then amount else 0 end) billed,
                sum(case when operation in ('SETTLEMENT','APPLY_CREDIT') then amount else 0 end) received,
                sum(case when operation='COST' then amount else 0 end) costs
              from fcms_service_movements m where m.service_id=? and m.operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT','COST')
              group by 1,2
            ), balances as (
              select b.client_key||'/'||a.id id,b.client_key,coalesce(p.name||' ('||p.client_number||')',b.client_key) client,
                a.code,a.name account,billed,received,billed-received closing,costs
              from totals b join gl_accounts a on a.id=b.account_id left join client_profile_directory p on p.client_key=b.client_key
            ) select * from balances where lower(client||' '||code||' '||account) like ? escape '!' order by
            """+order+" limit ? offset ?",(r,n)->new ClientBalance(r.getString("client_key"),r.getString("client"),r.getString("code"),
                r.getString("account"),r.getBigDecimal("billed"),r.getBigDecimal("received"),r.getBigDecimal("closing"),r.getBigDecimal("costs")),
                service,query.pattern(),query.getSize()+1,query.offset()),query);
    }
    public record Reconciliation(String code,String name,BigDecimal general,BigDecimal clients,BigDecimal difference) {}
    public List<Reconciliation> reconcile(long service) {
        access.require("accounting.read"); access.require("accounting.report"); access.require("client.read");
        return db.query("""
            with controls as (select distinct a.id,a.code,a.name from fcms_catalog_fields f join gl_accounts a on a.id=f.account_id
                  where f.catalog_id=? and a.classification='ASSET' and f.retired is null),
            general as (select l.account_id,sum(l.debit-l.credit) amount from gl_lines l join gl_journals j on j.id=l.journal_id
                  join controls c on c.id=l.account_id where j.state='POSTED' group by 1),
            clients as (select m.receivable_account_id,sum(m.expected-m.received) amount from gl_service_fee_movements m
                  join controls c on c.id=m.receivable_account_id group by 1)
            select c.code,c.name,coalesce(g.amount,0),coalesce(b.amount,0),coalesce(g.amount,0)-coalesce(b.amount,0)
             from controls c left join general g on g.account_id=c.id left join clients b on b.receivable_account_id=c.id
             order by c.code limit 32
            """,(r,n)->new Reconciliation(r.getString(1),r.getString(2),r.getBigDecimal(3),r.getBigDecimal(4),r.getBigDecimal(5)),service);
    }
    public record ServiceField(long id,String nameEn,String nameSw,long accountId,String code,String account,String classification,
                               boolean feeReceivable,boolean mainFee) {
        public String label(Locale locale){return "sw".equals(locale.getLanguage())?nameSw:nameEn;}
    }
    public List<ServiceField> serviceFields(long id) {
        readAccess();
        access.require("accounting.read");
        return db.query("""
            select f.id,f.name_en,f.name_sw,a.id,a.code,a.name,a.classification,f.fee_receivable,f.main_fee
            from fcms_catalog_fields f join gl_accounts a on a.id=f.account_id
            where f.catalog_id=? and f.scope='SERVICE' and f.retired is null order by f.position_no,f.id limit 32
            """,(r,n)->new ServiceField(r.getLong(1),r.getString(2),r.getString(3),r.getLong(4),r.getString(5),r.getString(6),r.getString(7),r.getBoolean(8),r.getBoolean(9)),id);
    }
    @Transactional
    public long save(String kind,Long id,CatalogForm f) {
        long actor=access.require("catalog.manage").id();
        String en=text(f.getNameEn(),"nameEn"),sw=text(f.getNameSw(),"nameSw");
        boolean type=kind.equals("TYPE");
        if(type && (f.getPrefix()==null || !f.getPrefix().matches("[A-Z][A-Z0-9]{0,11}"))) invalid("prefix");
        if(!type) {
            access.require("accounting.read");
            if(f.getTypeIds()==null || f.getTypeIds().isEmpty() || f.getTypeIds().size()>200 || f.getTypeIds().stream().anyMatch(Objects::isNull)) invalid("typeIds");
            if(f.getFields()==null || f.getFields().isEmpty() || f.getFields().size()>32) invalid("fields");
            var codes=new HashSet<Long>();
            var names=new HashSet<String>();
            for(int i=0;i<f.getFields().size();i++) {
                var row=f.getFields().get(i);
                String path="fields["+i+"].";
                if(row==null) invalid("fields");
                row.setNameEn(text(row.getNameEn(),path+"nameEn"));
                row.setNameSw(text(row.getNameSw(),path+"nameSw"));
                if(!names.add(row.getNameEn().toLowerCase(Locale.ROOT))) invalid(path+"nameEn");
                if(row.getAccountId()==null || !codes.add(row.getAccountId())) invalid(path+"accountId");
            }
        }
        boolean create=id==null;
        if(create && !type) {
            if(f.getRequestKey()==null) invalid("requestKey");
            db.query("select pg_advisory_xact_lock(hashtextextended(?,0))",(r,n)->0,"catalog/service/"+actor+"/"+f.getRequestKey());
            var existing=db.query("""
                select id,request_fingerprint
                from fcms_catalog where kind='SERVICE' and maker_id=? and create_key=?
                """,(r,n)->Map.entry(r.getLong("id"),r.getString("request_fingerprint")),actor,f.getRequestKey());
            if(!existing.isEmpty()) {
                if(!existing.getFirst().getValue().equals(serviceFingerprint(f,en,sw))) invalid("requestKey");
                return existing.getFirst().getKey();
            }
        }
        if(id==null) {
            if(type) {
                db.execute("lock table fcms_catalog in share row exclusive mode");
                if(db.queryForObject("select count(*) from fcms_catalog where kind='TYPE'",Integer.class)>=200) invalid("nameEn");
            }
            id=db.queryForObject("""
                    insert into fcms_catalog(kind,name_en,name_sw,slug,prefix)
                    values(?,?,?,case when ? then 'type-'||nextval('fcms_type_slug_seq') end,?) returning id
                    """,Long.class,kind,en,sw,type,type?f.getPrefix():null);
        } else {
            var old=load(id,true);
            if(!old.kind().equals(kind)) invalid("nameEn");
            stale(old,f);
            if(type && !old.prefix().equals(f.getPrefix())) invalid("prefix");
            db.update("update fcms_catalog set name_en=?,name_sw=?,active=?,revision=revision+1 where id=?",
                    en,sw,f.getActive(),id);
        }
        if(!type) {
            var ids=f.getTypeIds();
            if(ids==null || ids.size()>200) invalid("typeIds");
            db.update("delete from fcms_service_types where service_id=?",id);
            var unique=new LinkedHashSet<>(ids);
            int added=db.update("insert into fcms_service_types select ?,id from fcms_catalog where id=any(?) and kind='TYPE' and active",
                    id,unique.toArray(Long[]::new));
            if(added!=unique.size()) invalid("typeIds");
            saveFields(id,create?1:f.getRevision()+1,f.getFields());
            var marked=f.getFields().stream().filter(CatalogForm.FieldRow::isFeeReceivable)
                    .map(row->row.getAccountId()+(row.isMainFee()?"*":"")).toList();
            audit.record(actor,"catalog.fees","SERVICE",id,"Revision "+(create?1:f.getRevision()+1)+" fees (* main) "+marked);
        }
        if(create && !type) {
            long activity=accounting.provisionServiceActivity(en,f.getRequestKey());
            db.update("insert into fcms_service_activities(activity_id,service_id,primary_activity) values(?,?,true)",activity,id);
            db.update("update fcms_catalog set maker_id=?, create_key=?, request_fingerprint=? where id=?",
                    actor,f.getRequestKey(),serviceFingerprint(f,en,sw),id);
        }
        audit.record(actor,"catalog.save",kind,id,en);
        return id;
    }
    private String serviceFingerprint(CatalogForm form,String nameEn,String nameSw) {
        var terms=new java.util.TreeSet<>(form.getTypeIds());
        return json.writeValueAsString(List.of(nameEn,nameSw,terms,form.getFields().stream()
                .map(row->List.of(row.getNameEn(),row.getNameSw(),row.getAccountId(),row.isFeeReceivable(),row.isMainFee())).toList()));
    }
    private void saveFields(long id,long revision,List<CatalogForm.FieldRow> fields) {
        Long[] ids=fields.stream().map(CatalogForm.FieldRow::getAccountId).sorted().toArray(Long[]::new);
        var allowed=accounts.serviceAccounts(ids);
        var prior=serviceFields(id);
        var keep=new HashMap<Long,ServiceField>();
        for(var existing:prior) {
            if(fields.stream().anyMatch(row->row.getAccountId()==existing.accountId()
                    && row.getNameEn().equals(existing.nameEn()) && row.getNameSw().equals(existing.nameSw())))
                keep.put(existing.accountId(),existing);
        }
        var retiring=prior.stream().filter(row->!keep.containsKey(row.accountId())).map(ServiceField::id).toArray(Long[]::new);
        if(retiring.length>0) {
            if(Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from fcms_catalog_fields f where f.id=any(?) and (
                  exists(select 1 from gl_service_voucher_rows s join gl_journals j on j.id=s.journal_id
                    where j.state in ('DRAFT','SUBMITTED') and f.id in (s.financial_field_id,s.income_field_id))
                  or exists(select 1 from fcms_service_movements m where m.service_id=? and
                     m.operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT')
                     and f.account_id=case when m.operation='CHARGE' then m.debit_account_id else m.credit_account_id end
                     group by m.client_key having sum(case when m.operation='CHARGE' then m.amount else -m.amount end)<>0)))
                """,Boolean.class,retiring,id))) throw new FieldValidationException("catalog.fieldInUse","fields");
            db.update("update fcms_catalog_fields set retired=? where id=any(?)",revision,retiring);
        }
        var inserts=new ArrayList<Object[]>();
        var positions=new ArrayList<Object[]>();
        for(int i=0;i<fields.size();i++) {
            var row=fields.get(i);
            String path="fields["+i+"].";
            if(!allowed.containsKey(row.getAccountId())) invalid(path+"accountId");
            if(row.isFeeReceivable() && !"ASSET".equals(allowed.get(row.getAccountId())))
                throw new FieldValidationException("catalog.invalidFee",path+"feeReceivable");
            if(row.isMainFee() && !row.isFeeReceivable())
                throw new FieldValidationException("catalog.invalidMain",path+"mainFee");
            var existing=keep.get(row.getAccountId());
            if(existing==null) inserts.add(new Object[]{id,row.getNameEn(),row.getNameSw(),revision,row.getAccountId(),i,row.isFeeReceivable(),row.isMainFee()});
            else positions.add(new Object[]{i,row.isFeeReceivable(),row.isMainFee(),existing.id()});
        }
        if(!positions.isEmpty()) db.batchUpdate("update fcms_catalog_fields set position_no=?,fee_receivable=?,main_fee=? where id=?",positions);
        if(!inserts.isEmpty()) db.batchUpdate("""
            insert into fcms_catalog_fields(catalog_id,scope,name_en,name_sw,data_type,required,introduced,account_id,position_no,fee_receivable,main_fee)
            values(?,'SERVICE',?,?,'DECIMAL',true,?,?,?,?,?)
            """,inserts);
    }
    private static void stale(Definition d,CatalogForm f) {
        if(d.revision()!=f.getRevision()) throw new OptimisticLockingFailureException("stale");
    }
    @Transactional
    public void field(long id,Long retire,CatalogForm f) {
        long actor=access.require("catalog.manage").id();
        var d=load(id,true); stale(d,f);
        if(!"TYPE".equals(d.kind())) invalid("scope");
        long next=d.revision()+1;
        if(retire!=null) {
            if(db.update("update fcms_catalog_fields set retired=? where id=? and catalog_id=? and retired is null",next,retire,id)!=1) invalid("revision");
        } else {
            if(!"CLIENT".equals(f.getScope())) invalid("scope");
            if(f.getDataType()==null || !Set.of("TEXT","INTEGER","DECIMAL","DATE","BOOLEAN","CHOICE").contains(f.getDataType())) invalid("dataType");
            if(fields(id,f.getScope(),d.revision()).size()>=32) invalid("scope");
            var options=List.<String>of();
            if("CHOICE".equals(f.getDataType())) {
                if(f.getChoices()==null || f.getChoices().length()>4000) invalid("choices");
                options=f.getChoices().lines().map(String::trim).filter(s->!s.isEmpty()).distinct().toList();
                if(options.isEmpty() || options.size()>50 || options.stream().anyMatch(s->s.length()>80)) invalid("choices");
            }
            db.update("insert into fcms_catalog_fields(catalog_id,scope,name_en,name_sw,data_type,required,choices,introduced) values(?,?,?,?,?,?,?,?)",
                    id,f.getScope(),text(f.getNameEn(),"nameEn"),text(f.getNameSw(),"nameSw"),f.getDataType(),f.getRequired(),options.toArray(String[]::new),next);
        }
        db.update("update fcms_catalog set revision=? where id=?",next,id);
        audit.record(actor,"catalog.fields.revise",d.kind(),id,"Revision "+next);
    }
    public List<Field> fields(long id,String scope,long revision) {
        readAccess();
        if(!"CLIENT".equals(scope)) invalid("scope");
        return db.query("""
                select * from fcms_catalog_fields where catalog_id=? and scope=? and introduced<=? and (retired is null or retired>?)
                order by id limit 32
                """,(r,i)->new Field(r.getLong("id"),r.getString("scope"),r.getString("name_en"),r.getString("name_sw"),
                r.getString("data_type"),r.getBoolean("required"),List.of((String[])r.getArray("choices").getArray())),id,scope,revision,revision);
    }
    public String validatedValues(List<Field> fields,Map<String,String> values) {
        var remaining=new HashMap<>(values);
        var result=new LinkedHashMap<String,String>();
        for(var field:fields) {
            String key=Long.toString(field.id()),path="values["+key+"]";
            String value=Objects.toString(remaining.remove(key),"").strip();
            if(value.isEmpty()) { if(field.required()) invalid(path); continue; }
            if(value.length()>500) invalid(path);
            try {
                switch(field.type()) {
                    case "INTEGER" -> value=Long.valueOf(value).toString();
                    case "DECIMAL" -> { if(!value.matches("-?[0-9]{1,14}([.][0-9]{1,6})?")) invalid(path); }
                    case "DATE" -> value=LocalDate.parse(value).toString();
                    case "BOOLEAN" -> { if(!Set.of("true","false").contains(value)) invalid(path); }
                    case "CHOICE" -> { if(!field.choices().contains(value)) invalid(path); }
                    default -> { }
                }
            } catch(NumberFormatException | java.time.DateTimeException ex) { invalid(path); }
            result.put(key,value);
        }
        if(!remaining.isEmpty()) invalid("revision");
        return json.writeValueAsString(result);
    }
    public Map<String,String> decode(String data) {
        return json.readValue(data,new tools.jackson.core.type.TypeReference<Map<String,String>>() {});
    }
    private static String text(String value,String field) {
        if(value==null || value.isBlank() || value.strip().length()>100) invalid(field);
        return value.strip();
    }
    static void invalid(String field) { throw new FieldValidationException("error.invalid",field); }
}

