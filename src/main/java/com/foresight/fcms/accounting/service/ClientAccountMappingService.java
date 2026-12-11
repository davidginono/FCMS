package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.dto.*;
import com.foresight.fcms.shared.validation.FieldValidationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import java.util.*;
import java.time.Instant;

/** Configuration only: this service never changes clients, balances, journals or posting rules. */
@Service
@Validated
public class ClientAccountMappingService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;
    private final PostingMappingService templates;
    private final AccountingService accounts;
    public ClientAccountMappingService(JdbcTemplate db, AccessService access, AuditService audit,
                                      PostingMappingService templates, AccountingService accounts) {
        this.db=db; this.access=access; this.audit=audit; this.templates=templates; this.accounts=accounts;
    }
    public record Mapping(long id, String category, String field, long transactionId, String transaction,
                          Long templateId, String debit, String credit, String state, long makerId,
                          String maker, String checker, String reason, String reviewReason, long version,
                          Instant createdAt, Instant reviewedAt) {}
    public record Choice(long id, String name) {}
    private static final String SELECT = """
        select c.*,t.code||' '||t.name transaction_name,coalesce(d.code||' '||d.name,'') debit,
         coalesce(a.code||' '||a.name,'') credit,u.first_name||' '||u.last_name maker,
         coalesce(v.first_name||' '||v.last_name,'') checker
        from gl_client_finance_mappings c join gl_transactions t on t.id=c.transaction_id
        join iam_staff_directory u on u.id=c.maker_id left join iam_staff_directory v on v.id=c.checker_id
        left join gl_mapping_rules r on r.mapping_id=c.template_id and r.component='TOTAL'
        left join gl_accounts d on d.id=r.debit_account_id left join gl_accounts a on a.id=r.credit_account_id
        """;
    private Mapping row(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Mapping(r.getLong("id"),r.getString("category"),r.getString("field"),r.getLong("transaction_id"),
                r.getString("transaction_name"),r.getObject("template_id",Long.class),r.getString("debit"),r.getString("credit"),
                r.getString("state"),r.getLong("maker_id"),r.getString("maker"),r.getString("checker"),r.getString("reason"),
                r.getString("review_reason"),r.getLong("version"),r.getTimestamp("created_at").toInstant(),
                r.getTimestamp("reviewed_at")==null?null:r.getTimestamp("reviewed_at").toInstant());
    }
    @Transactional(readOnly=true)
    public Mapping find(long id) {
        access.require("client.accounts.read");
        return db.query(SELECT+" where c.id=?",this::row,id).stream().findFirst()
                .orElseThrow(()->new IllegalArgumentException("error.missing"));
    }
    @Transactional(readOnly=true)
    public RegisterPage<Mapping> register(String category, RegisterQuery q) {
        access.require("client.accounts.read"); ClientAccountField.category(category); q.validate();
        if (!Set.of("","PENDING","APPROVED","REJECTED","RETIRED").contains(q.getStatus()))
            throw new IllegalArgumentException("error.invalid");
        String order=q.order(Map.of("id","c.id","field","c.field","transaction","transaction_name",
                "debit","debit","credit","credit","status","c.state","maker","maker","date","c.created_at"));
        // Qualify the shared stable tie-breaker in this joined register.
        order=order.replace(", id ",", c.id ");
        if(order.startsWith("id "))order="c."+order;
        return RegisterPage.of(db.query(SELECT+" where c.category=? and (?='' or c.state=?) and lower(c.field||' '||t.name||' '||u.first_name||' '||u.last_name||' '||coalesce(d.name,'')||' '||coalesce(a.name,'')) like ? escape '!' order by "+order+" limit ? offset ?",
                this::row,category,q.getStatus(),q.getStatus(),q.pattern(),q.getSize()+1,q.offset()),q);
    }
    @Transactional(readOnly=true)
    public ChoicePage<Choice> choices(String category, String field, String search, int page) {
        access.require("client.accounts.configure"); access.require("client.accounts.read");
        var f=ClientAccountField.field(category,field);
        if(search==null||search.length()>100||page<0||page>1000)throw new IllegalArgumentException("error.invalid");
        var q=new RegisterQuery();q.setSearch(search);
        return ChoicePage.from(db.query("""
            select t.id,t.name from gl_transactions t join gl_activities a on a.id=t.activity_id
            join gl_posting_mappings m on m.transaction_id=t.id and m.state='APPROVED'
            join gl_mapping_rules r on r.mapping_id=m.id and r.component='TOTAL'
            join gl_accounts d on d.id=r.debit_account_id join gl_accounts c on c.id=r.credit_account_id
            where t.active and a.active and t.source_event='MANUAL_JOURNAL' and m.voucher_kind=?
             and d.active and c.active and d.depth=4 and c.depth=4 and d.id<>c.id
             and d.cash_account=? and c.cash_account=? and d.classification=? and c.classification=?
             and (select count(*) from gl_mapping_rules x where x.mapping_id=m.id)=1
             and lower(t.code||' '||t.name) like ? escape '!' order by t.name,t.id limit 26 offset ?
            """,(r,n)->new Choice(r.getLong(1),r.getString(2)),f.kind(),!f.expense()&&f!=ClientAccountField.WHT,
                f.expense(),f.expense()?"EXPENSE":"ASSET",f.expense()?"ASSET":f==ClientAccountField.CREDIT?"LIABILITY":"INCOME",q.pattern(),page*25),page);
    }
    private void slot(String category,String field) {
        db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","FCMS_CLIENT_ACCOUNTS/"+category+"/"+field);
    }
    private PostingMapping validateTemplate(long transaction, ClientAccountField f, Long expected) {
        var mapping=templates.currentForTransaction(transaction)
                .orElseThrow(()->new FieldValidationException("client.accounts.templateInvalid","transactionId"));
        if(expected!=null&&mapping.id()!=expected)throw new FieldValidationException("client.accounts.templateChanged","transactionId");
        mapping=templates.forPreparation(mapping.id(),"MANUAL_JOURNAL");
        var rules=templates.rules(mapping.id());
        if(!mapping.voucherKind().equals(f.kind())||rules.size()!=1||!rules.getFirst().component().equals("TOTAL"))
            throw new FieldValidationException("client.accounts.templateInvalid","transactionId");
        var debit=accounts.account(rules.getFirst().debitAccountId());var credit=accounts.account(rules.getFirst().creditAccountId());
        boolean valid=debit.active()&&credit.active()&&debit.depth()==4&&credit.depth()==4&&debit.id()!=credit.id();
        if(f==ClientAccountField.WHT)valid &= debit.classification().equals("ASSET")&&!debit.cashAccount()
                &&credit.classification().equals("INCOME")&&!credit.cashAccount();
        else if(f.expense())valid &= debit.classification().equals("EXPENSE")&&!debit.cashAccount()&&credit.cashAccount()&&credit.classification().equals("ASSET");
        else valid &= debit.cashAccount()&&debit.classification().equals("ASSET")&&!credit.cashAccount()
                &&credit.classification().equals(f==ClientAccountField.CREDIT?"LIABILITY":"INCOME");
        if(!valid)throw new FieldValidationException("client.accounts.templateInvalid","transactionId");
        return mapping;
    }
    @Transactional
    public long propose(@Valid ClientAccountMappingForm f) {
        var actor=access.require("client.accounts.configure");actor.require("client.accounts.read");
        var field=ClientAccountField.field(f.getCategory(),f.getField());
        String hash=signature(f.getCategory(),f.getField(),f.getTransactionId(),f.getReason().trim());
        db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","FCMS_CLIENT_ACCOUNT_REQUEST/"+actor.id()+"/"+f.getRequestKey());
        var retry=db.queryForList("select id,payload_hash from gl_client_finance_mappings where maker_id=? and request_key=?",actor.id(),f.getRequestKey());
        if(!retry.isEmpty()) {
            if(!hash.equals(retry.getFirst().get("payload_hash")))throw new IllegalArgumentException("error.conflict");
            return ((Number)retry.getFirst().get("id")).longValue();
        }
        slot(f.getCategory(),f.getField());
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from gl_client_finance_mappings where category=? and field=? and state='PENDING')",Boolean.class,f.getCategory(),f.getField())))
            throw new FieldValidationException("client.accounts.pendingExists","field");
        var template=validateTemplate(f.getTransactionId(),field,null);
        long id=db.queryForObject("insert into gl_client_finance_mappings(category,field,transaction_id,template_id,maker_id,reason,request_key,payload_hash) values (?,?,?,?,?,?,?,?) returning id",
                Long.class,f.getCategory(),f.getField(),f.getTransactionId(),template.id(),actor.id(),f.getReason().trim(),f.getRequestKey(),hash);
        audit.record(actor.id(),"client.accounts.proposed","gl_client_finance_mappings",id,
                f.getCategory()+"/"+f.getField()+"; template="+template.id()+"; "+f.getReason().trim());
        return id;
    }
    @Transactional
    public void review(long id, @Valid ClientAccountReviewForm f, String action) {
        var actor=access.require("client.accounts.review");actor.require("client.accounts.read");
        if(!Set.of("approve","reject").contains(action))throw new IllegalArgumentException("error.invalid");
        var initial=find(id);slot(initial.category(),initial.field());
        db.queryForList("select id from gl_client_finance_mappings where id=? for update",Long.class,id);
        var old=find(id);
        if(old.version()!=f.getVersion()||!old.state().equals("PENDING"))throw new OptimisticLockingFailureException("stale");
        if(old.makerId()==actor.id())throw new IllegalArgumentException("gl.reporting.independent");
        if(action.equals("approve")) {
            if(old.templateId()==null)throw new FieldValidationException("client.accounts.templateChanged","transactionId");
            validateTemplate(old.transactionId(),ClientAccountField.field(old.category(),old.field()),old.templateId());
            db.update("update gl_client_finance_mappings set state='RETIRED',version=version+1 where category=? and field=? and state='APPROVED'",old.category(),old.field());
        }
        db.update("update gl_client_finance_mappings set state=?,checker_id=?,review_reason=?,reviewed_at=current_timestamp,version=version+1 where id=? and version=?",
                action.equals("approve")?"APPROVED":"REJECTED",actor.id(),f.getReason().trim(),id,f.getVersion());
        audit.record(actor.id(),"client.accounts."+action,"gl_client_finance_mappings",id,
                old.category()+"/"+old.field()+"; template="+old.templateId()+"; "+f.getReason().trim());
    }
    private static String signature(Object... values) {
        try {
            var bytes=new java.io.ByteArrayOutputStream();
            try(var out=new java.io.DataOutputStream(bytes)) {
                for(var value:values)out.writeUTF(String.valueOf(value));
            }
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch(java.io.IOException|java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("Configuration fingerprint unavailable",e);
        }
    }
}
