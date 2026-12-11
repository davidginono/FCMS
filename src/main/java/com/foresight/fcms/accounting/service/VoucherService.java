package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.client.service.ClientDirectoryService;
import com.foresight.fcms.shared.dto.*;
import com.foresight.fcms.shared.validation.FieldValidationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import java.math.BigDecimal;
import java.util.*;

/** Microfinance pair/split transactions, adapted to the FCMS reviewed ledger. */
@Service @Validated
public class VoucherService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final PostingMappingService mappings;
    private final JournalService journals;
    private final ClientDirectoryService clients;
    private final AuditService audit;
    private final PettyCashService pettyCash;
    private final EquityReportingService equity;
    private final ServiceVoucherService services;
    public VoucherService(JdbcTemplate db, AccessService access, PostingMappingService mappings,
            JournalService journals, ClientDirectoryService clients, AuditService audit, PettyCashService pettyCash, EquityReportingService equity, ServiceVoucherService services) {
        this.db=db;this.access=access;this.mappings=mappings;this.journals=journals;this.clients=clients;this.audit=audit;
        this.pettyCash=pettyCash;
        this.equity=equity;
        this.services=services;
    }
    public static String kind(String route) {
        return switch(route) { case "receipts" -> "RECEIPT"; case "payments" -> "PAYMENT"; case "journals" -> "JOURNAL"; default -> throw new IllegalArgumentException("error.invalid"); };
    }
    public static String route(String kind) {
        return switch(kind) { case "RECEIPT" -> "receipts";case "PAYMENT" -> "payments"; default -> "journals"; };
    }
    public record Account(long id,String name,boolean cash) {}
    public record MappingChoice(long id,String name,String component,long debitAccountId,long creditAccountId,String cashFlow,long activityId) {}
    public record Entry(String side,Account account,BigDecimal amount) {}
    public record Row(int ordinal,Long mappingId,String transactionName,String component,String description,
                      BigDecimal amount,Account debit,Account credit,List<Entry> entries,Long activityId,String activityName) {
        public List<Entry> postings() { return entries.isEmpty()?List.of(new Entry("DEBIT",debit,amount),new Entry("CREDIT",credit,amount)):entries; }
    }
    public record Preview(List<Row> rows,BigDecimal total,String clientName,List<ServiceVoucherService.ServiceRow> serviceRows,String flow,List<CashAllocation> cashAllocations) {}
    public record CashAllocation(int ordinal,long accountId,long reportingId,String flow,BigDecimal amount) {}
    public record Header(long journalId,String number,String party,Long activityId,Long moneyAccountId,String clientKey,String clientName) {}
    public record NumberReservation(String number) {}

    @Transactional
    public NumberReservation reserve(String kind,UUID request,java.time.LocalDate date) {
        var actor=access.require("accounting.write");
        if(request==null || date==null || date.getYear()<1900 || date.getYear()>2200 || !Set.of("RECEIPT","PAYMENT","JOURNAL").contains(kind))throw new IllegalArgumentException("error.invalid");
        db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","FCMS_GL/"+actor.id()+"/"+request);
        var old=db.queryForList("select * from gl_voucher_number_reservations where actor_id=? and request_key=? for update",actor.id(),request);
        if(!old.isEmpty()) {
            var reservation=old.getFirst();
            if(!kind.equals(reservation.get("kind")))throw new IllegalArgumentException("error.conflict");
            if(date.equals(((java.sql.Date)reservation.get("effective_date")).toLocalDate()))return new NumberReservation((String)reservation.get("number"));
            if(reservation.get("journal_id")!=null)throw new IllegalArgumentException("error.conflict");
        }
        long sequence=db.queryForObject("select nextval('gl_voucher_number_sequence')",Long.class);
        String number=(kind.equals("RECEIPT")?"RV":kind.equals("PAYMENT")?"PV":"JV")+"-"+date.getYear()+"-"+String.format(Locale.ROOT,"%06d",sequence);
        db.update("insert into gl_voucher_number_reservations(actor_id,request_key,kind,effective_date,number) values (?,?,?,?,?) on conflict(actor_id,request_key) do update set effective_date=excluded.effective_date,number=excluded.number",actor.id(),request,kind,date,number);
        return new NumberReservation(number);
    }

    @Transactional(readOnly=true)
    public Optional<Header> header(long id) {
        access.require("accounting.read");
        return db.query("select * from gl_vouchers where journal_id=?",(r,n)->new Header(r.getLong("journal_id"),r.getString("number"),r.getString("party"),r.getObject("activity_id",Long.class),r.getObject("money_account_id",Long.class),r.getString("client_key"),r.getString("client_name")),id).stream().findFirst();
    }
    @Transactional(readOnly=true)
    public List<Row> rows(long id) {
        access.require("accounting.read");
        var postings=new HashMap<Integer,List<Entry>>();
        db.query("select p.ordinal,p.side,p.amount,p.account_id,l.account_code||' '||l.account_name name from gl_voucher_postings p join gl_lines l on l.journal_id=p.journal_id and l.line_number=p.line_number where p.journal_id=? order by p.ordinal,p.entry_no limit 500",
            (org.springframework.jdbc.core.RowCallbackHandler)r->postings.computeIfAbsent(r.getInt("ordinal"),key->new ArrayList<>()).add(new Entry(r.getString("side"),new Account(r.getLong("account_id"),r.getString("name"),false),r.getBigDecimal("amount"))),id);
        return db.query("select * from gl_voucher_rows where journal_id=? order by ordinal limit 50",
            (r,n)->new Row(r.getInt("ordinal"),r.getObject("mapping_id",Long.class),r.getString("transaction_name"),r.getString("component"),r.getString("description"),r.getBigDecimal("amount"),null,null,List.copyOf(postings.getOrDefault(r.getInt("ordinal"),List.of())),r.getObject("activity_id",Long.class),r.getString("activity_name")),id);
    }

    @Transactional(readOnly=true)
    public ChoicePage<MappingChoice> choices(String kind,Long activity,String search,int page) {
        access.require("accounting.write");
        if(!Set.of("RECEIPT","PAYMENT","JOURNAL").contains(kind) || activity==null || search==null || search.length()>100 || page<0 || page>1000)throw new IllegalArgumentException("error.invalid");
        var q=new RegisterQuery();q.setSearch(search);
        return ChoicePage.from(db.query("select m.id,t.name,r.component,r.debit_account_id,r.credit_account_id,m.cash_flow from gl_posting_mappings m join gl_transactions t on t.id=m.transaction_id join gl_activities a on a.id=t.activity_id join gl_mapping_rules r on r.mapping_id=m.id where a.id=? and a.active and t.active and m.state='APPROVED' and m.voucher_kind=? and lower(t.code||' '||t.name) like ? escape '!' order by t.code,t.id,r.component limit 26 offset ?",
                (r,n)->new MappingChoice(r.getLong(1),r.getString(2),r.getString(3),r.getLong(4),r.getLong(5),r.getString(6),activity),activity,kind,q.pattern(),page*25),page);
    }
    @Transactional(readOnly=true)
    public List<MappingChoice> formChoices(String kind, Collection<Long> activityIds) {
        access.require("accounting.write");
        if (activityIds.isEmpty()) return List.of();
        if (activityIds.size() > 51) throw new IllegalArgumentException("error.invalid");
        return db.query("""
                select a.id, choice.* from gl_activities a cross join lateral (
                    select m.id as mapping_id,t.name,r.component,r.debit_account_id,r.credit_account_id,m.cash_flow
                    from gl_transactions t join gl_posting_mappings m on m.transaction_id=t.id
                    join gl_mapping_rules r on r.mapping_id=m.id
                    where t.activity_id=a.id and t.active and m.state='APPROVED' and m.voucher_kind=?
                    order by t.code,t.id,r.component limit 25
                ) choice where a.id=any(?) and a.active order by a.id
                """, (r,n) -> new MappingChoice(r.getLong("mapping_id"),r.getString("name"),r.getString("component"),
                    r.getLong("debit_account_id"),r.getLong("credit_account_id"),r.getString("cash_flow"),r.getLong("id")),
                kind,(Object) activityIds.toArray(Long[]::new));
    }

    @Transactional(readOnly=true)
    public ChoicePage<Account> accounts(String search,int page,String purpose) {
        access.require("accounting.write");
        if(search==null || search.length()>100 || page<0 || page>1000 || !Set.of("","MONEY","OTHER","EXPENSE","PETTY").contains(purpose))throw new IllegalArgumentException("error.invalid");
        var q=new RegisterQuery();q.setSearch(search);
        if(purpose.equals("PETTY")) {
            var a=pettyCash.expenseAccount();
            return new ChoicePage<>(a.name().toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT)) || a.code().contains(search)
                    ? List.of(new Account(a.id(),a.code()+" "+a.name(),true)):List.of(),page,false);
        }
        if(purpose.equals("EXPENSE"))return ChoicePage.from(db.query("select id,code||' '||name,cash_account from gl_accounts where active and depth=4 and classification='EXPENSE' and lower(code||' '||name) like ? escape '!' order by code,id limit 26 offset ?",
                (r,n)->new Account(r.getLong(1),r.getString(2),r.getBoolean(3)),q.pattern(),page*25),page);
        return ChoicePage.from(db.query("select id,code||' '||name,cash_account from gl_accounts where active and depth=4 and (?='' or cash_account=(?='MONEY')) and (not cash_account or fcms_cash_choice(id)) and lower(code||' '||name) like ? escape '!' order by code,id limit 26 offset ?",
                (r,n)->new Account(r.getLong(1),r.getString(2),r.getBoolean(3)),purpose,purpose,q.pattern(),page*25),page);
    }
    @Transactional
    public Preview preview(String kind,@jakarta.validation.Valid VoucherForm form) {
        access.require("accounting.write");
        return resolve(kind,form);
    }
    @Transactional
    public long create(String kind,@jakarta.validation.Valid VoucherForm form,boolean submit) {
        var actor=access.require("accounting.write");
        if(form.getEquity()) {actor.require("accounting.report");actor.require("accounting.setup");}
        String hash=fingerprint(kind,form,submit);
        db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","FCMS_GL/"+actor.id()+"/"+form.getRequestKey());
        var previous=db.queryForList("select j.id,v.payload_hash from gl_journals j left join gl_vouchers v on v.journal_id=j.id where j.maker_id=? and j.request_key=?",actor.id(),form.getRequestKey());
        if(!previous.isEmpty()) {
            if(!hash.equals(previous.getFirst().get("payload_hash")))throw new IllegalArgumentException("error.conflict");
            return ((Number)previous.getFirst().get("id")).longValue();
        }
        var preview=resolve(kind,form);
        var journal=new JournalForm();journal.setKind(kind);journal.setDate(form.getDate());journal.setReference(form.getReference());
        journal.setDescription(form.getDescription().isBlank()?preview.rows().getFirst().description():form.getDescription());
        journal.setEvidenceReference(form.getEvidenceReference().isBlank()?form.getReference():form.getEvidenceReference());
        journal.setCashFlow(preview.flow());journal.setRequestKey(form.getRequestKey());
        var lines=new ArrayList<JournalLineForm>();
        for(var row:preview.rows()) for(var posting:row.postings()) {
            var line=new JournalLineForm();line.setAccountId(posting.account().id());line.setDescription(row.description());
            if(posting.side().equals("DEBIT"))line.setDebit(posting.amount());else line.setCredit(posting.amount());lines.add(line);
        }
        journal.setLines(lines);
        long id=journals.createDraft(journal);
        String number=reserve(kind,form.getRequestKey(),form.getDate()).number();
        db.update("update gl_voucher_number_reservations set journal_id=? where actor_id=? and request_key=? and journal_id is null",id,actor.id(),form.getRequestKey());
        Long money=kind.equals("JOURNAL")?null:preview.rows().stream().flatMap(row->row.postings().stream()).filter(e->e.side().equals(kind.equals("RECEIPT")?"DEBIT":"CREDIT")).map(e->e.account().id()).findFirst().orElseThrow();
        db.update("insert into gl_vouchers(journal_id,number,party,activity_id,money_account_id,client_key,client_name,payload_hash,row_count,total,reference) values (?,?,?,?,?,?,?,?,?,?,?)",id,number,form.getParty().trim(),form.getActivityId(),money,form.getClientKey(),preview.clientName(),hash,preview.rows().size(),preview.total(),form.getReference().trim());
        int lineNumber=0;
        var capturedRows=new ArrayList<Object[]>();var entries=new ArrayList<Object[]>();var references=new TreeSet<Long>();
        for(var row:preview.rows()) {
            capturedRows.add(new Object[]{id,row.ordinal(),row.mappingId(),row.component(),row.transactionName(),row.description(),row.amount(),row.debit()==null?null:row.debit().id(),row.credit()==null?null:row.credit().id(),row.activityId(),row.activityName()});
            int entryNo=0;
            for(var posting:row.postings()) {
                entries.add(new Object[]{id,row.ordinal(),++entryNo,++lineNumber,posting.side(),posting.account().id(),posting.amount()});
                if(!kind.equals("JOURNAL") && posting.account().cash())references.add(posting.account().id());
            }
        }
        db.batchUpdate("insert into gl_voucher_rows(journal_id,ordinal,mapping_id,component,transaction_name,description,amount,debit_account_id,credit_account_id,activity_id,activity_name) values (?,?,?,?,?,?,?,?,?,?,?)",capturedRows);
        db.batchUpdate("insert into gl_voucher_entries(journal_id,ordinal,entry_no,line_number,side,account_id,amount) values (?,?,?,?,?,?,?)",entries);
        if(!references.isEmpty())db.batchUpdate("insert into gl_voucher_money_references(journal_id,account_id,reference) values (?,?,?)",references.stream().map(account->new Object[]{id,account,form.getReference().trim()}).toList());
        if(!preview.cashAllocations().isEmpty()) db.batchUpdate("""
            insert into gl_voucher_cash_allocations(journal_id,ordinal,account_id,reporting_id,cash_flow,amount)
            values(?,?,?,?,?,?)
            """,preview.cashAllocations().stream().map(a->new Object[]{id,a.ordinal(),a.accountId(),a.reportingId(),a.flow(),a.amount()}).toList());
        services.capture(id,form.getClientKey(),preview.serviceRows());
        equity.capture(id,kind,form);
        if(submit)journals.transition(id,0,"submit","");
        audit.record(actor.id(),submit?"accounting.voucher.submit":"accounting.voucher.draft","gl_journals",id,number+"; "+preview.rows().size()+" transactions");
        return id;
    }
    private record Input(String side,Long accountId,BigDecimal amount,String field) {}
    private Preview resolve(String kind,VoucherForm f) {
        if(!Set.of("RECEIPT","PAYMENT","JOURNAL").contains(kind))throw new IllegalArgumentException("error.invalid");
        EquityReporting.Classification classification=null;
        if(f.getEquity()) {
            if(f.getActivityId()!=null || f.getPettyCashExpense() || f.getRows().stream().anyMatch(r->r.getMappingId()!=null || r.getActivityId()!=null))fail("activityChoice","equity.error.activity");
            classification=equity.resolve(kind,f.getEquityChoice());
            if(f.getEquityReason()==null || f.getEquityReason().isBlank() || f.getEquityReason().length()>500)fail("equityReason","error.required");
        } else if(!f.getEquityChoice().isBlank() || !f.getEquityReason().isBlank())fail("activityChoice","equity.error.activity");
        Long pettyAccount=pettyCash.account().map(PettyCashService.Account::id).orElse(null);
        if(f.getPettyCashExpense()) {
            if(!kind.equals("PAYMENT") || f.getActivityId()!=null || f.getRows().stream().anyMatch(r->r.getActivityId()!=null))fail("activityId","petty.expenseOnly");
            pettyAccount=pettyCash.expenseAccount().id();
        }
        if(!kind.equals("JOURNAL") && f.getParty().isBlank())fail("party","voucher.error.party");
        boolean needsMoney=!kind.equals("JOURNAL") && f.getActivityId()==null && f.getRows().stream().anyMatch(r->r.getActivityId()==null && r.getEntries().isEmpty());
        if(needsMoney && f.getMoneyAccountId()==null)fail("moneyAccountId","accounting.error.accounts");
        if(kind.equals("JOURNAL") && f.getMoneyAccountId()!=null)fail("moneyAccountId","error.invalid");
        String client="";
        if (!f.getClientKey().isBlank() && !f.getClientCategory().isBlank()
                && !f.getClientKey().startsWith(f.getClientCategory() + ":")) fail("clientKey", "error.invalid");
        if(!f.getClientKey().isBlank())try {client=clients.voucherClient(f.getClientKey()).name();}catch(IllegalArgumentException e){fail("clientKey","error.invalid");}
        var activityIds = new TreeSet<Long>();
        if (f.getActivityId() != null) activityIds.add(f.getActivityId());
        for (var row : f.getRows()) {
            if (row.getActivityId() != null) activityIds.add(row.getActivityId());
        }
        var activityNames = new HashMap<Long, String>();
        if (!activityIds.isEmpty())
            db.query("select id,name from gl_activities where active and id=any(?) order by id for share",
                    (org.springframework.jdbc.core.RowCallbackHandler) r -> activityNames.put(r.getLong(1), r.getString(2)),
                    (Object) activityIds.toArray(Long[]::new));
        if (f.getActivityId() != null && !activityNames.containsKey(f.getActivityId()))
            fail("activityId", "config.error.inactive");
        Map<Long,PostingMappingService.VoucherTemplate> selected;
        try {selected=mappings.voucherTemplates(f.getRows().stream().map(VoucherForm.Row::getMappingId).filter(Objects::nonNull).distinct().toList());}
        catch(IllegalArgumentException e){throw new FieldValidationException("gl.source.mappingChanged","rows");}
        Long cashGroup=kind.equals("JOURNAL")?null:db.queryForObject("select id from gl_accounts where code='111000' and active",Long.class);
        var plans=new ArrayList<List<Input>>();var names=new ArrayList<String>();var ids=new TreeSet<Long>();int entryCount=0;
        for(int i=0;i<f.getRows().size();i++) {
            var row=f.getRows().get(i);BigDecimal rowAmount=amount(row,i);String field="rows["+i+"]",name="";var inputs=new ArrayList<Input>();
            Long activityId = row.getActivityId() == null ? f.getActivityId() : row.getActivityId();
            if(row.getCashAccountId()!=null && (activityId==null || cashGroup==null))
                fail(field+".cashAccountId","error.invalid");
            if(!row.getEntries().isEmpty()) {
                if(activityId!=null || row.getMappingId()!=null || !"TOTAL".equals(row.getComponent()))fail(field+".entries","voucher.error.mapping");
                if(row.getEntries().size()<2)fail(field+".entries","voucher.error.entries");
                for(int e=0;e<row.getEntries().size();e++){var input=row.getEntries().get(e);inputs.add(new Input(input.getSide(),input.getAccountId(),input.getAmount(),field+".entries["+e+"]"));}
            } else {
                Long debit=row.getDebitAccountId(),credit=row.getCreditAccountId();
                if(activityId!=null) {
                    var mapping=selected.get(row.getMappingId());
                    if (!activityNames.containsKey(activityId)) fail(field + ".activityId", "config.error.inactive");
                    if(mapping==null || !mapping.kind().equals(kind) || !Objects.equals(mapping.activityId(),activityId))fail(field+".mappingId","voucher.error.mapping");
                    var rule=mapping.rules().stream().filter(r->r.component().equals(row.getComponent())).findFirst().orElse(null);
                    if(rule==null)fail(field+".mappingId","gl.source.mappingChanged");
                    debit=rule.debitAccountId();credit=rule.creditAccountId();name=mapping.name();
                    if(cashGroup!=null && cashGroup.equals(kind.equals("RECEIPT")?debit:credit)) {
                        if(row.getCashAccountId()==null)fail(field+".cashAccountId","error.required");
                        if(kind.equals("RECEIPT")) debit=row.getCashAccountId(); else credit=row.getCashAccountId();
                    } else if(row.getCashAccountId()!=null) fail(field+".cashAccountId","error.invalid");
                    if(!f.isChartFlow() && !Set.of("NONE","INTERNAL").contains(mapping.flow()) && !f.getCashFlow().equals(mapping.flow()))fail("cashFlow","accounting.error.mappingFlow");
                } else if(row.getMappingId()!=null)fail(field+".mappingId","voucher.error.mapping");
                if(kind.equals("RECEIPT")){if(activityId==null)debit=f.getMoneyAccountId();else if(f.getMoneyAccountId()!=null && !Objects.equals(debit,f.getMoneyAccountId()))fail("moneyAccountId","accounting.error.mappingAccounts");}
                if(kind.equals("PAYMENT")){if(activityId==null)credit=f.getMoneyAccountId();else if(f.getMoneyAccountId()!=null && !Objects.equals(credit,f.getMoneyAccountId()))fail("moneyAccountId","accounting.error.mappingAccounts");}
                String visible=activityId!=null?"mappingId":kind.equals("RECEIPT")?"creditAccountId":kind.equals("PAYMENT")?"debitAccountId":debit==null?"debitAccountId":"creditAccountId";
                if(debit==null || credit==null || debit.equals(credit))fail(field+"."+visible,"accounting.error.mappingAccounts");
                inputs.add(new Input("DEBIT",debit,rowAmount,field+"."+(activityId!=null?"mappingId":kind.equals("RECEIPT")?"moneyAccountId":"debitAccountId")));
                inputs.add(new Input("CREDIT",credit,rowAmount,field+"."+(activityId!=null?"mappingId":kind.equals("PAYMENT")?"moneyAccountId":"creditAccountId")));
            }
            entryCount+=inputs.size();if(entryCount>500)fail(field+".entries","voucher.error.entries");
            inputs.forEach(input->ids.add(input.accountId()));plans.add(inputs);names.add(name);
        }
        var expenseIds=new HashSet<Long>();
        var accountTypes=new HashSet<String>();
        var accounts=db.query("select id,code||' '||name,cash_account,classification from gl_accounts where id=any(?) and active and depth=4 and (not cash_account or fcms_cash_choice(id)) order by id for share",(r,n)->{accountTypes.add(r.getString(4));if(r.getString(4).equals("EXPENSE"))expenseIds.add(r.getLong(1));return new Account(r.getLong(1),r.getString(2),r.getBoolean(3));},(Object)ids.toArray(Long[]::new));
        if(classification!=null)EquityReportingService.validateAccounts(classification,accountTypes);
        var byId=new HashMap<Long,Account>();accounts.forEach(a->byId.put(a.id(),a));
        if(needsMoney && (!byId.containsKey(f.getMoneyAccountId()) || !byId.get(f.getMoneyAccountId()).cash()))fail("moneyAccountId","accounting.error.accounts");
        var result=new ArrayList<Row>();BigDecimal total=BigDecimal.ZERO,cashDelta=BigDecimal.ZERO;boolean hasCash=false;
        for(int i=0;i<plans.size();i++) {
            var row=f.getRows().get(i);BigDecimal rowAmount=amount(row,i);var entries=new ArrayList<Entry>();var debits=new HashSet<Long>();var credits=new HashSet<Long>();BigDecimal debitTotal=BigDecimal.ZERO,creditTotal=BigDecimal.ZERO;
            for(var input:plans.get(i)) {
                boolean debit=input.side().equals("DEBIT");var account=byId.get(input.accountId());
                String path=input.field()+(row.getEntries().isEmpty()?"":".accountId");if(path.endsWith(".moneyAccountId"))path="moneyAccountId";
                if(Objects.equals(row.getCashAccountId(),input.accountId()) && input.accountId()!=null) path="rows["+i+"].cashAccountId";
                if(account==null || !(debit?debits:credits).add(account.id()))fail(path,"accounting.error.accounts");
                if(!kind.equals("JOURNAL") && account.cash()!=(kind.equals("RECEIPT")?debit:!debit))fail(path,"accounting.error.mappingDirection");
                if(f.getPettyCashExpense() && (debit?!expenseIds.contains(account.id()):!Objects.equals(account.id(),pettyAccount)))fail(path,"petty.expenseOnly");
                var amount=input.amount().setScale(2,java.math.RoundingMode.UNNECESSARY);
                if(debit)debitTotal=debitTotal.add(amount);else creditTotal=creditTotal.add(amount);
                if(account.cash()){hasCash=true;cashDelta=cashDelta.add(debit?amount:amount.negate());}
                entries.add(new Entry(input.side(),account,amount));
            }
            if(!Collections.disjoint(debits,credits))fail("rows["+i+"].entries","accounting.error.mappingAccounts");
            if(kind.equals("PAYMENT") && pettyAccount!=null && credits.contains(pettyAccount) && !expenseIds.containsAll(debits))fail("rows["+i+"].entries","petty.expenseOnly");
            if(debitTotal.compareTo(rowAmount)!=0 || creditTotal.compareTo(rowAmount)!=0)fail("rows["+i+"].entries","accounting.error.balance");
            String description=row.getDescription().trim();
            if(description.isBlank())description=names.get(i);
            if(description.isBlank())fail("rows["+i+"].description","form.required");
            boolean split=!row.getEntries().isEmpty();
            Long activityId = row.getActivityId() == null ? f.getActivityId() : row.getActivityId();
            result.add(new Row(i+1,row.getMappingId(),names.get(i),row.getComponent(),description,rowAmount,split?null:entries.get(0).account(),split?null:entries.get(1).account(),split?List.copyOf(entries):List.of(),activityId,activityId==null?"":activityNames.get(activityId)));
            total=total.add(rowAmount);
        }
        if(!f.isChartFlow() && (cashDelta.signum()!=0?!Set.of("OPERATING","INVESTING","FINANCING").contains(f.getCashFlow()):!f.getCashFlow().equals(hasCash?"INTERNAL":"NONE")))fail("cashFlow","accounting.error.mappingFlow");
        if(total.compareTo(new BigDecimal("999999999999.99"))>0)fail("rows","voucher.error.total");
        var serviceRows = services.resolve(kind, f, result);
        var allocations=f.isChartFlow()?allocateCash(result):List.<CashAllocation>of();
        var kinds=allocations.stream().map(CashAllocation::flow).distinct().toList();
        String flow=!f.isChartFlow()?f.getCashFlow():kinds.isEmpty()?(hasCash?"INTERNAL":"NONE"):kinds.size()==1?kinds.getFirst():"MIXED";
        if(f.isChartFlow() && cashDelta.signum()==0 && kinds.size()==1) flow="MIXED";
        return new Preview(List.copyOf(result),total,client,serviceRows,flow,allocations);
    }
    private static BigDecimal amount(VoucherForm.Row row,int index) {
        if(row.getEntries().isEmpty()) {
            if(row.getAmount()==null)fail("rows["+index+"].amount","form.required");
            return row.getAmount().setScale(2,java.math.RoundingMode.UNNECESSARY);
        }
        BigDecimal value=row.getEntries().stream().filter(e->"DEBIT".equals(e.getSide())).map(VoucherForm.Entry::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(value.signum()<=0)fail("rows["+index+"].entries","accounting.error.balance");
        if(value.compareTo(new BigDecimal("999999999999.99"))>0)fail("rows["+index+"].entries","voucher.error.total");
        return value.setScale(2,java.math.RoundingMode.UNNECESSARY);
    }
    private static void fail(String field,String code){throw new FieldValidationException(code,field);}
    private record CashPolicy(long id,String flow){}
    private List<CashAllocation> allocateCash(List<Row> rows) {
        var counterpartIds=rows.stream().filter(row->row.postings().stream().anyMatch(e->e.account().cash()))
                .flatMap(row->row.postings().stream()).filter(e->!e.account().cash())
                .map(e->e.account().id()).distinct().toArray(Long[]::new);
        var policies=new HashMap<Long,CashPolicy>();
        db.query("""
            select id,account_id,cash_flow from gl_account_reporting
            where account_id=any(?) and state='APPROVED' and cash_flow<>''
            order by account_id for share
            """,(org.springframework.jdbc.core.RowCallbackHandler)r->policies.put(r.getLong(2),new CashPolicy(r.getLong(1),r.getString(3))),
                (Object)counterpartIds);
        var result=new ArrayList<CashAllocation>();
        for(var row:rows) {
            var postings=row.postings();
            var money=postings.stream().filter(p->p.account().cash()).toList();
            var counterparts=postings.stream().filter(p->!p.account().cash()).toList();
            if(money.isEmpty() || counterparts.isEmpty()) continue;
            String side=money.getFirst().side();
            String field="rows["+(row.ordinal()-1)+"].amount";
            if(money.stream().anyMatch(p->!p.side().equals(side)) || counterparts.stream().anyMatch(p->p.side().equals(side)))
                fail(field,"voucher.cashFlowSplit");
            for(var counterpart:counterparts) {
                var policy=policies.get(counterpart.account().id());
                if(policy==null) fail(field,"voucher.cashFlowAccount");
                result.add(new CashAllocation(row.ordinal(),counterpart.account().id(),policy.id(),policy.flow(),
                        side.equals("DEBIT")?counterpart.amount():counterpart.amount().negate()));
            }
        }
        return List.copyOf(result);
    }

    private static String fingerprint(String kind,VoucherForm f,boolean submit) {
        try {
            var bytes=new java.io.ByteArrayOutputStream();
            try(var out=new java.io.DataOutputStream(bytes)) {
                for(Object value:List.of(kind,f.getDate(),f.getParty(),f.getReference(),f.getDescription(),f.getEvidenceReference(),f.getClientKey(),String.valueOf(f.getActivityId()),String.valueOf(f.getMoneyAccountId()),f.isChartFlow()?"COA":f.getCashFlow(),submit))out.writeUTF(String.valueOf(value));
                int index=0;
                for(var row:f.getRows()){out.writeUTF(String.valueOf(row.getMappingId()));out.writeUTF(row.getComponent());out.writeUTF(row.getDescription());out.writeUTF(amount(row,index++).toPlainString());out.writeUTF(String.valueOf(row.getDebitAccountId()));out.writeUTF(String.valueOf(row.getCreditAccountId()));if(!row.getEntries().isEmpty()){out.writeUTF("SPLIT_V1");out.writeInt(row.getEntries().size());for(var entry:row.getEntries()){out.writeUTF(entry.getSide());out.writeLong(entry.getAccountId());out.writeUTF(entry.getAmount().setScale(2).toPlainString());}}}
                if (f.getRows().stream().anyMatch(row -> row.getActivityId() != null)) {
                    out.writeUTF("ROW_ACTIVITIES_V1");
                    for (var row : f.getRows()) out.writeUTF(String.valueOf(row.getActivityId()));
                }
                if(f.getRows().stream().anyMatch(row->row.getCashAccountId()!=null)) {
                    out.writeUTF("CASH_SELECTION_V1");
                    for(var row:f.getRows()) out.writeUTF(String.valueOf(row.getCashAccountId()));
                }
                if (f.getFinancialYearId() != null || f.getRows().stream().anyMatch(row -> row.getSmsUnits() != 0)) {
                    out.writeUTF("SERVICE_ROWS_V1");
                    out.writeUTF(String.valueOf(f.getFinancialYearId()));
                    for (var row : f.getRows()) out.writeLong(row.getSmsUnits());
                }
                if(f.getPettyCashExpense())out.writeUTF("PETTY_EXPENSE_V1");
                if(f.getEquity()){out.writeUTF("EQUITY_V1");out.writeUTF(f.getEquityChoice());out.writeUTF(f.getEquityReason());}
            }
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        }catch(java.io.IOException|java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
