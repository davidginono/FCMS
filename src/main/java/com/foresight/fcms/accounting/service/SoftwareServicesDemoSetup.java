package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.AccountForm;
import com.foresight.fcms.accounting.dto.ActivityForm;
import com.foresight.fcms.accounting.dto.PostingMappingForm;
import com.foresight.fcms.accounting.dto.TransactionConfigForm;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Profile("service-demo & !prod")
public class SoftwareServicesDemoSetup implements ApplicationRunner {
    private final JdbcTemplate db;
    private final Environment environment;
    private final TransactionTemplate transactions;
    private final AccountingService accounts;
    private final ActivityTransactionService configuration;
    private final PostingMappingService mappings;

    public SoftwareServicesDemoSetup(JdbcTemplate db, Environment environment, TransactionTemplate transactions,
            AccountingService accounts, ActivityTransactionService configuration, PostingMappingService mappings) {
        this.db = db;
        this.environment = environment;
        this.transactions = transactions;
        this.accounts = accounts;
        this.configuration = configuration;
        this.mappings = mappings;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        String url = environment.getRequiredProperty("spring.datasource.url");
        if (!url.matches("jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/fcms_demo_[a-z0-9_]+(?:[?][^ ]*)?"))
            throw new IllegalStateException("Service demo setup requires a dedicated loopback fcms_demo_ database");
        String actual = db.queryForObject("select current_database()", String.class);
        if (actual == null || !actual.startsWith("fcms_demo_"))
            throw new IllegalStateException("Service demo setup requires a dedicated demo database");
        String maker = environment.getRequiredProperty("fcms.demo.maker");
        String reviewer = environment.getRequiredProperty("fcms.demo.reviewer");
        if (maker.equalsIgnoreCase(reviewer))
            throw new IllegalStateException("Service demo setup requires different configuration and review actors");
        var previous = SecurityContextHolder.getContext();
        try {
            transactions.executeWithoutResult(transaction -> seed(maker,reviewer));
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private void seed(String maker, String reviewer) {
        db.queryForList("select pg_advisory_xact_lock(hashtextextended('FCMS_SERVICE_DEMO_SETUP',0))");
        authenticate(maker);
        long cash = account(byCode("111000"),"Demo software services bank",true,true);
        long receivables = account(byCode("110000"),"Demo software-service receivables",false,false);
        long revenue = account(account(byCode("500000"),"Demo service revenue",false,false),
                "Demo software-service revenue",false,false);
        long expenses = account(account(byCode("400000"),"Demo service expenses",false,false),
                "Demo software-service expenses",false,false);
        long liabilities = account(byCode("210000"),"Demo client credit and clearing",false,false);
        for (String service : List.of("System Fee","Training","Mobile App Fee","Installation",
                "Reinstallation","Hosting Fee","ESS")) {
            long control = account(receivables,service + " receivable",true,false);
            long income = account(revenue,service + " revenue",true,false);
            long activity = activity(service,"FEE",control);
            template(maker,reviewer,activity,service + " charge","JOURNAL",control,income);
            template(maker,reviewer,activity,service + " settlement","RECEIPT",cash,control);
        }
        long programmerCost = account(expenses,"Programmer cost expense",true,false);
        template(maker,reviewer,activity("Programmer Cost","COST",null),
                "Pay programmer cost","PAYMENT",programmerCost,cash);
        long clientCredit = account(liabilities,"Unapplied client credit",true,false);
        template(maker,reviewer,activity("Client Credit","CREDIT",null),
                "Receive client credit","RECEIPT",cash,clientCredit);
        long smsSales = account(revenue,"Bulk SMS sales",true,false);
        long smsPurchase = account(expenses,"Bulk SMS purchases",true,false);
        long sms = activity("Bulk SMS","SMS",null);
        template(maker,reviewer,sms,"SMS stock purchase","PAYMENT",smsPurchase,cash);
        template(maker,reviewer,sms,"SMS client sale","RECEIPT",cash,smsSales);

    }

    private long account(long parent, String name, boolean posting, boolean cash) {
        var existing = db.queryForList("select id from gl_accounts where parent_id=? and name=?",Long.class,parent,name);
        if (!existing.isEmpty()) return existing.getFirst();
        var form = new AccountForm();
        form.setMode(posting ? "POSTING" : "GROUP");
        form.setParentId(parent);
        form.setName(name);
        form.setCode(accounts.nextAccountCode(parent,form.getMode()));
        form.setNormalBalance(accounts.account(parent).normalBalance());
        form.setCashAccount(cash);
        return accounts.saveAccount(null,form);
    }

    private long byCode(String code) {
        return db.queryForObject("select id from gl_accounts where code=?",Long.class,code);
    }

    private long activity(String name, String mode, Long receivable) {
        var form = new ActivityForm();
        form.setName(name);
        form.setClientMode(mode);
        form.setReceivableAccountId(receivable);
        form.setRequestKey(key("activity/" + name));
        return configuration.createActivity(form);
    }

    private void template(String maker,String reviewer,long activity,String name,String kind,long debit,long credit) {
        var form = new TransactionConfigForm();
        form.setActivityId(activity);
        form.setName(name);
        form.setVoucherKind(kind);
        form.setCashFlow(kind.equals("JOURNAL") ? "NONE" : "OPERATING");
        form.setPolicyReference("Synthetic software-services demo");
        form.setRequestKey(key("transaction/" + name));
        var rule = new PostingMappingForm.RuleForm();
        rule.setDebitAccountId(debit);
        rule.setCreditAccountId(credit);
        form.getRules().add(rule);
        long id = configuration.createTransaction(form);
        var proposal = mappings.latest(id).orElseThrow();
        if (!proposal.state().equals("PENDING")) return;
        authenticate(reviewer);
        try {
            configuration.reviewTemplate(id,proposal.id(),proposal.version(),configuration.transaction(id).version(),
                    "approve","Independent local demo configuration");
        } finally {
            authenticate(maker);
        }
    }

    private static UUID key(String name) {
        return UUID.nameUUIDFromBytes(("FCMS_SERVICE_DEMO/" + name).getBytes(StandardCharsets.UTF_8));
    }

    private static void authenticate(String subject) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(subject,"",List.of()));
        SecurityContextHolder.setContext(context);
    }
}
