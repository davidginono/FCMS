package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.EquityReporting.*;
import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.shared.dto.*;
import com.foresight.fcms.shared.validation.FieldValidationException;
import com.foresight.fcms.auth.service.AccessService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.*;

/** Reviewed reporting metadata. No operation changes ledger entries or balances. */
@Service
public class EquityReportingService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;
    private final JsonMapper json = JsonMapper.builder().build();

    public EquityReportingService(JdbcTemplate db, AccessService access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Setup effective() {
        access.require("accounting.report");
        return db.query("select payload from gl_equity_reporting where kind='SETUP' and target_id=0 and state='APPROVED'",
                (r, n) -> json.readValue(r.getString(1), Setup.class))
                .stream().findFirst().orElseGet(Setup::empty);
    }

    @Transactional(readOnly = true)
    public List<Long> effectiveRevisionIds(LocalDate from, LocalDate to) {
        access.require("accounting.report");
        return db.queryForList(
                "select r.id from gl_equity_reporting r where r.state='APPROVED' and"
                    + " (r.kind='SETUP' or exists(select 1 from gl_journals j where"
                    + " coalesce(j.reverses_id,j.id)=r.target_id and j.state='POSTED' and"
                    + " j.effective_date between ? and ?)) order by r.id",
                Long.class, from, to);
    }

    public record Layout(long revision, Setup setup) {}
    public record Revision(long id, String kind, long target, String state, long maker, long version,
                           String reason, Setup setup, Classification classification) {}
    public record JournalChoice(long id, LocalDate date, String reference, String kind, long revision,
                                Classification classification) {}
    public record AccountChoice(long id, String name) {}

    public boolean canConfigure() {
        var actor=access.current();
        return actor.has("accounting.report") && actor.has("accounting.setup");
    }
    private AccessService.Actor configure() {
        var actor=access.require("accounting.report");actor.require("accounting.setup");return actor;
    }
    private Layout currentLayout() {
        return db.query("select id,payload from gl_equity_reporting where kind='SETUP' and state='APPROVED' and target_id=0",
                (r,n)->new Layout(r.getLong(1),json.readValue(r.getString(2),Setup.class)))
                .stream().findFirst().orElse(new Layout(0,Setup.empty()));
    }
    @Transactional(readOnly=true)
    public Layout layout() { access.require("accounting.report");return currentLayout(); }

    public static List<Category> types(String kind) {
        return Arrays.stream(Category.values()).filter(c->c!=Category.UNCLASSIFIED)
                .filter(c->kind.equals("JOURNAL") || c!=Category.TRANSFER && c!=Category.EARNINGS_TRANSFER).toList();
    }
    @Transactional(readOnly=true)
    public List<Option> options(String kind) {
        configure();var layout=currentLayout();var result=new ArrayList<Option>();
        for(var category:types(kind))result.add(new Option(category.name(),new Classification(category)));
        if(kind.equals("JOURNAL"))for(int i=0;i<layout.setup().movements().size();i++) {
            var row=layout.setup().movements().get(i);String key=row.key()==null || row.key().isBlank()?"custom-"+layout.revision()+"-"+i:row.key();
            result.add(new Option(key,new Classification(row.category(),key,row.name(),row.nameSw())));
        }
        return List.copyOf(result);
    }
    @Transactional(readOnly=true)
    public Classification resolve(String kind,String choice) {
        configure();
        return options(kind).stream().filter(o->o.value().equals(choice)).map(Option::classification).findFirst()
                .orElseThrow(()->new FieldValidationException("equity.error.choice","equityChoice"));
    }
    public static void validateAccounts(Classification selection,Collection<String> types) {
        var category=selection.category();
        boolean earnings=types.contains("INCOME") || types.contains("EXPENSE");
        if(!types.contains("EQUITY") || category==Category.UNCLASSIFIED
                || Set.of(Category.CONTRIBUTION,Category.DISTRIBUTION,Category.OCI).contains(category) && earnings
                || category==Category.TRANSFER && types.stream().anyMatch(t->!t.equals("EQUITY"))
                || category==Category.EARNINGS_TRANSFER && (!earnings || types.stream().anyMatch(t->!Set.of("EQUITY","INCOME","EXPENSE").contains(t))))
            throw new FieldValidationException("equity.error.accounts","equityChoice");
    }
    @Transactional(readOnly=true)
    public List<AccountChoice> accounts() {
        configure();var result=db.query("select id,code||' '||name from gl_accounts where depth=4 and classification='EQUITY' order by code,id limit 1001",
                (r,n)->new AccountChoice(r.getLong(1),r.getString(2)));
        if(result.size()>1000)throw new IllegalArgumentException("error.narrowReport");return result;
    }
    @Transactional(readOnly=true)
    public EquityLayoutForm edit(String type,int index,long revision) {
        configure();var layout=currentLayout();if(layout.revision()!=revision)throw new IllegalArgumentException("error.conflict");
        var f=new EquityLayoutForm();f.setRevision(revision);
        if(type.equals("groups")) {
            if(index<0 || index>layout.setup().components().size())throw new IllegalArgumentException("error.invalid");
            if(index<layout.setup().components().size()) {var c=layout.setup().components().get(index);f.setName(c.name());f.setNameSw(c.nameSw());f.setAccounts(c.accounts());f.setRetained(c.retained());}
        } else if(type.equals("movements")) {
            if(index<0 || index>layout.setup().movements().size())throw new IllegalArgumentException("error.invalid");
            if(index<layout.setup().movements().size()){var r=layout.setup().movements().get(index);f.setName(r.name());f.setNameSw(r.nameSw());f.setCategory(r.category().name());}
        } else throw new IllegalArgumentException("error.invalid");
        f.setPosition(index+1);return f;
    }
    @Transactional
    public long saveItem(String type,int index,EquityLayoutForm f) {
        var actor=configure();
        if(f==null || f.getRequestKey()==null || f.getRevision()<0)throw new IllegalArgumentException("error.invalid");
        if(f.getAccounts()==null || f.getAccounts().size()>1000)fail("accounts","error.invalid");
        text(f.getReason(),500,"reason");
        String hash=hash(type+":"+index+":"+json.writeValueAsString(f));
        lock("SETUP",0);Long retry=retry(actor.id(),f.getRequestKey(),hash);if(retry!=null)return retry;
        var layout=currentLayout();if(layout.revision()!=f.getRevision())throw new IllegalArgumentException("error.conflict");
        var groups=new ArrayList<>(layout.setup().components());var rows=new ArrayList<>(layout.setup().movements());
        var list=type.equals("groups")?groups:rows;
        if(!Set.of("groups","movements").contains(type) || index<0 || index>list.size() || f.getRemove() && index==list.size())throw new IllegalArgumentException("error.invalid");
        if(!f.getRemove()) {text(f.getName(),100,"name");optionalText(f.getNameSw(),100,"nameSw");}
        if(type.equals("groups")) {
            if(index<groups.size())groups.remove(index);
            if(!f.getRemove()) {
                if(f.getPosition()<1 || f.getPosition()>groups.size()+1)fail("position","error.invalid");
                groups.add(f.getPosition()-1,new Component(f.getName().trim(),f.getNameSw().trim(),f.getAccounts(),f.getRetained()));
            }
        } else {
            var previous=index<rows.size()?rows.remove(index):null;
            if(!f.getRemove()) {
                Category category;try{category=Category.valueOf(f.getCategory());}catch(RuntimeException invalid){throw new FieldValidationException("equity.error.choice","category");}
                if(category==Category.UNCLASSIFIED)fail("category","equity.error.choice");
                if(f.getPosition()<1 || f.getPosition()>rows.size()+1)fail("position","error.invalid");
                var changed=new MovementRow(f.getName().trim(),f.getNameSw().trim(),category);
                if(previous!=null && previous.name().equals(changed.name()) && previous.nameSw().equals(changed.nameSw()) && previous.category()==category)changed=previous;
                rows.add(f.getPosition()-1,changed);
            }
        }
        if(groups.size()>9 || rows.size()>30)fail("name","equity.error.limit");
        var used=new HashSet<Long>();var names=new HashSet<String>();int retained=0;
        var allowed=new HashSet<>(accounts().stream().map(AccountChoice::id).toList());
        for(var c:groups) {
            if(!names.add(c.name().toLowerCase(Locale.ROOT)))fail("name","equity.error.duplicate");
            if(c.accounts().isEmpty() || c.accounts().stream().anyMatch(a->!allowed.contains(a)||!used.add(a)))fail("accounts","equity.error.accounts");
            if(c.retained())retained++;
        }
        if(retained>1)fail("retained","equity.error.retained");
        if(groups.size()+(retained==0?1:0)+(used.containsAll(allowed)?0:1)>10)fail("accounts","gl.equity.columnLimit");
        names.clear();for(var row:rows)if(!names.add(row.name().toLowerCase(Locale.ROOT)))fail("name","equity.error.duplicate");
        var updated=new Setup(groups,rows);
        if(updated.equals(layout.setup()))return 0;
        long revision=db.queryForObject("select nextval(pg_get_serial_sequence('gl_equity_reporting','id'))",Long.class);
        for(int i=0;i<rows.size();i++) {
            var row=rows.get(i);
            if(row.key()==null || row.key().isBlank())rows.set(i,new MovementRow(row.name(),row.nameSw(),row.category(),"custom-"+revision+"-"+i));
        }
        return propose("SETUP",0,layout.revision(),json.writeValueAsString(new Setup(groups,rows)),f.getReason(),actor.id(),f.getRequestKey(),hash,revision);
    }
    @Transactional(readOnly=true)
    public Revision revision(long id) {
        access.require("accounting.report");
        return db.query("select * from gl_equity_reporting where id=?",(r,n)->new Revision(r.getLong("id"),r.getString("kind"),r.getLong("target_id"),r.getString("state"),r.getLong("maker_id"),r.getLong("version"),r.getString("reason"),
                r.getString("kind").equals("SETUP")?json.readValue(r.getString("payload"),Setup.class):null,
                r.getString("kind").equals("JOURNAL")?json.readValue(r.getString("payload"),Classification.class):null),id)
                .stream().findFirst().orElseThrow(()->new IllegalArgumentException("error.missing"));
    }
    @Transactional(readOnly=true)
    public RegisterPage<Revision> pending(RegisterQuery q) {
        access.require("accounting.report");
        return RegisterPage.of(db.query("select id,kind,target_id,state,maker_id,version,reason from gl_equity_reporting where state='PENDING' order by id limit ? offset ?",
                (r,n)->new Revision(r.getLong(1),r.getString(2),r.getLong(3),r.getString(4),r.getLong(5),r.getLong(6),r.getString(7),null,null),q.getSize()+1,q.getPage()*q.getSize()),q);
    }
    @Transactional
    public void review(long id,long version,boolean approve,String reason) {
        var actor=access.require("accounting.report");actor.require("accounting.review");text(reason,500,"reason");
        var revision=revision(id);lock(revision.kind(),revision.target());
        revision=revision(id);
        if(!revision.state().equals("PENDING") || revision.maker()==actor.id() || revision.version()!=version)throw new IllegalArgumentException("error.conflict");
        decide(id,revision.kind(),revision.target(),actor.id(),approve,reason);
        audit.record(actor.id(),approve?"accounting.equity.approve":"accounting.equity.reject","gl_equity_reporting",id,reason);
    }
    private void decide(long id,String kind,long target,long checker,boolean approve,String reason) {
        if(approve)db.update("update gl_equity_reporting set state='RETIRED',retired_by=?,retired_at=current_timestamp,replaced_by=?,version=version+1 where kind=? and target_id=? and state='APPROVED'",checker,id,kind,target);
        db.update("update gl_equity_reporting set state=?,checker_id=?,reviewed_at=current_timestamp,review_reason=?,version=version+1 where id=? and state='PENDING'",approve?"APPROVED":"REJECTED",checker,reason,id);
    }
    @Transactional(readOnly=true)
    public RegisterPage<JournalChoice> movements(RegisterQuery q) {
        access.require("accounting.report");
        q.validate();
        String order=switch(q.getSort()){case "date"->"j.effective_date";case "reference"->"j.reference";case "kind"->"j.kind";case "movement"->"coalesce(nullif(r.payload->>'name',''),r.payload->>'category','UNCLASSIFIED')";default->"j.id";};
        return RegisterPage.of(db.query("select j.id,j.effective_date,j.reference,j.kind,coalesce(r.id,0),r.payload from gl_journals j left join gl_equity_reporting r on r.kind='JOURNAL' and r.target_id=j.id and r.state='APPROVED' where j.state='POSTED' and j.kind<>'OPENING' and j.reverses_id is null and exists(select 1 from gl_lines l join gl_accounts a on a.id=l.account_id where l.journal_id=j.id and a.classification='EQUITY') and (?::date is null or j.effective_date>=?) and (?::date is null or j.effective_date<=?) and lower(j.reference) like ? escape '!' order by "+order+" "+q.getDirection()+",j.id limit ? offset ?",
                (r,n)->new JournalChoice(r.getLong(1),r.getObject(2,LocalDate.class),r.getString(3),r.getString(4),r.getLong(5),r.getString(6)==null?new Classification(Category.UNCLASSIFIED):json.readValue(r.getString(6),Classification.class)),
                q.getFrom(),q.getFrom(),q.getTo(),q.getTo(),q.pattern(),q.getSize()+1,q.getPage()*q.getSize()),q);
    }
    @Transactional(readOnly=true)
    public long journalRevision(long journal) {
        configure();
        if(db.queryForList("select id from gl_journals where id=? and state='POSTED' and kind<>'OPENING' and reverses_id is null and exists(select 1 from gl_lines l join gl_accounts a on a.id=l.account_id where l.journal_id=? and a.classification='EQUITY')",Long.class,journal,journal).isEmpty())throw new IllegalArgumentException("error.missing");
        return db.queryForList("select id from gl_equity_reporting where kind='JOURNAL' and target_id=? and state='APPROVED'",Long.class,journal).stream().findFirst().orElse(0L);
    }
    @Transactional
    public long classify(long journal,EquityMovementForm f) {
        var actor=configure();
        if(f==null || f.getRequestKey()==null || f.getRevision()<0)throw new IllegalArgumentException("error.invalid");
        String hash=hash(journal+":"+json.writeValueAsString(f));lock("JOURNAL",journal);
        Long retry=retry(actor.id(),f.getRequestKey(),hash);if(retry!=null)return retry;
        var kinds=db.queryForList("select kind from gl_journals where id=? and state='POSTED' and kind<>'OPENING' and reverses_id is null for share",String.class,journal);
        if(kinds.isEmpty())throw new IllegalArgumentException("error.missing");
        Classification selection;
        try{selection=resolve(kinds.getFirst(),f.getChoice());validateJournal(journal,selection);}
        catch(FieldValidationException invalid){throw new FieldValidationException(invalid.getMessage(),"choice");}
        return propose("JOURNAL",journal,f.getRevision(),json.writeValueAsString(selection),f.getReason(),actor.id(),f.getRequestKey(),hash,null);
    }
    private void validateJournal(long id,Classification selection) {
        validateAccounts(selection,db.queryForList("select distinct a.classification from gl_lines l join gl_accounts a on a.id=l.account_id where l.journal_id=?",String.class,id));
    }
    private long propose(String kind,long target,long base,String payload,String reason,long maker,UUID request,String hash,Long reservedId) {
        text(reason,500,"reason");if(request==null)throw new IllegalArgumentException("error.invalid");
        var current=db.queryForList("select id from gl_equity_reporting where kind=? and target_id=? and state='APPROVED'",Long.class,kind,target);
        if((current.isEmpty()?0:current.getFirst())!=base || !db.queryForList("select id from gl_equity_reporting where kind=? and target_id=? and state='PENDING'",Long.class,kind,target).isEmpty())throw new IllegalArgumentException("error.conflict");
        long id=db.queryForObject("insert into gl_equity_reporting(id,kind,target_id,base_id,payload,reason,maker_id,request_key,payload_hash) values (coalesce(?,nextval(pg_get_serial_sequence('gl_equity_reporting','id'))),?,?,?,?::jsonb,?,?,?,?) returning id",Long.class,reservedId,kind,target,base==0?null:base,payload,reason.trim(),maker,request,hash);
        audit.record(maker,"accounting.equity.propose","gl_equity_reporting",id,reason);return id;
    }
    private Long retry(long maker,UUID request,String hash) {
        var rows=db.queryForList("select id,payload_hash from gl_equity_reporting where maker_id=? and request_key=?",maker,request);
        if(rows.isEmpty())return null;if(!hash.equals(rows.getFirst().get("payload_hash")))throw new IllegalArgumentException("error.conflict");return ((Number)rows.getFirst().get("id")).longValue();
    }
    private void lock(String kind,long target) { db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","fcms-equity/"+kind+"/"+target); }
    private static String hash(String value) {
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static void fail(String field,String key) {throw new FieldValidationException(key,field);}
    private static void text(String value,int max,String field) {if(value==null || value.isBlank())fail(field,"error.required");optionalText(value,max,field);}
    private static void optionalText(String value,int max,String field) {
        boolean multiline=field.equals("reason") || field.equals("equityReason");
        if(value==null || value.length()>max || value.chars().anyMatch(c->(c<32 || c==127) && !(multiline && (c=='\n' || c=='\r' || c=='\t'))))fail(field,"error.invalid");
    }

    @Transactional
    public void capture(long journal,String kind,VoucherForm f) {
        if(!f.getEquity())return;var actor=configure();
        if(db.queryForList("select id from gl_journals where id=? and maker_id=? and request_key=? and kind=? and state='DRAFT'",Long.class,journal,actor.id(),f.getRequestKey(),kind).isEmpty())
            throw new org.springframework.security.access.AccessDeniedException("Access denied");
        var selection=resolve(kind,f.getEquityChoice());text(f.getEquityReason(),500,"equityReason");
        validateJournal(journal,selection);
        db.update("insert into gl_voucher_equity(journal_id,payload,reason) values (?,?::jsonb,?)",journal,json.writeValueAsString(selection),f.getEquityReason().trim());
    }
    /** Called inside the existing independent journal-posting transaction. */
    @Transactional
    public void posted(long journal) {
        var actor=access.require("accounting.review");
        var rows=db.queryForList("select e.payload::text payload,e.reason,j.maker_id,j.request_key,j.checker_id from gl_voucher_equity e join gl_journals j on j.id=e.journal_id where j.id=? and j.state='POSTED'",journal);
        if(rows.isEmpty())return;var row=rows.getFirst();
        if(((Number)row.get("checker_id")).longValue()!=actor.id())throw new org.springframework.security.access.AccessDeniedException("Access denied");
        String payload=(String)row.get("payload"),reason=(String)row.get("reason");
        validateJournal(journal,json.readValue(payload,Classification.class));lock("JOURNAL",journal);
        long id=propose("JOURNAL",journal,0,payload,reason,((Number)row.get("maker_id")).longValue(),(UUID)row.get("request_key"),hash(payload+reason),null);
        decide(id,"JOURNAL",journal,actor.id(),true,reason);
        audit.record(actor.id(),"accounting.equity.voucherPosted","gl_equity_reporting",id,reason);
    }
    @Transactional(readOnly=true)
    public Classification captured(long journal) {
        access.require("accounting.read");
        return db.query("select coalesce(r.payload,e.payload)::text from gl_journals j left join gl_equity_reporting r on r.kind='JOURNAL' and r.target_id=coalesce(j.reverses_id,j.id) and r.state='APPROVED' left join gl_voucher_equity e on e.journal_id=coalesce(j.reverses_id,j.id) where j.id=? and coalesce(r.payload,e.payload) is not null",
                (r,n)->json.readValue(r.getString(1),Classification.class),journal).stream().findFirst().orElse(null);
    }
}
