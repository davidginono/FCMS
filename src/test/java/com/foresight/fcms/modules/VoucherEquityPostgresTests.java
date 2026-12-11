package com.foresight.fcms.modules;

import static org.junit.jupiter.api.Assertions.*;
import static com.foresight.fcms.shared.time.ApplicationCalendar.today;
import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.accounting.dto.EquityReporting.*;
import com.foresight.fcms.accounting.service.*;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.shared.validation.FieldValidationException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.util.*;
import java.net.*;
import java.net.http.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "fcms.mail.initial-delay=86400000","fcms.mail.interval=86400000","fcms.backup.interval=86400000",
        "spring.autoconfigure.exclude=org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"})
@EnabledIfEnvironmentVariable(named="FCMS_TEST_DB_URL",matches="jdbc:postgresql://127.0.0.1:5432/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VoucherEquityPostgresTests {
    static final String SCHEMA="voucher_equity_"+UUID.randomUUID().toString().replace("-","");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",()->System.getenv("FCMS_TEST_DB_URL")+"?currentSchema="+SCHEMA);
        p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
    }
    @Autowired JdbcTemplate db;
    @Autowired VoucherService vouchers;
    @Autowired JournalService journals;
    @Autowired AccountingService accounts;
    @Autowired EquityReportingService equity;
    @Autowired StatementService statements;
    @Autowired StatementPresentation presentation;
    @Autowired StatementDrillService drills;
    @Autowired JournalDocumentService documents;
    @Autowired AccountingDocumentPdfService pdf;
    @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactions;
    @LocalServerPort int port;
    long cash,capital,reserve,income,maker,checker,layoutRevision;
    String choice;
    final String password="Synthetic-Equity-123!";
    void actor(int n){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(n==1?"admin@fcms.local":n==2?"equity-checker@test.invalid":"equity-reader@test.invalid","",List.of()));}
    @BeforeEach void login(){actor(1);}
    @AfterEach void logout(){SecurityContextHolder.clearContext();}
    @BeforeAll void setup() {
        OperationalTestClaims.enable(db);
        maker=db.queryForObject("select id from users where email='admin@fcms.local'",Long.class);
        checker=db.queryForObject("insert into users(first_name,last_name,email,password,status_id,role_id) values ('Equity','Checker','equity-checker@test.invalid',?,1,1) returning id",Long.class,passwords.encode(password));
        db.update("update users set password=? where id=?",passwords.encode(password),maker);
        db.update("insert into users(first_name,last_name,email,password,status_id,role_id) values ('Equity','Reader','equity-reader@test.invalid',?,1,2)",passwords.encode(password));
        db.update("insert into role_claims(role_id,claim) values (2,'accounting.read'),(2,'accounting.report'),(2,'accounting.write') on conflict do nothing");
        actor(1);cash=account("111001","Synthetic cash","ASSET",true);capital=account("311001","Synthetic capital","EQUITY",false);reserve=account("321001","Synthetic reserve","EQUITY",false);income=account("511001","Synthetic income","INCOME",false);
        AccountingHistoryFixtures.books(db,today().withDayOfYear(1),"ZERO","admin@fcms.local","equity-checker@test.invalid");
        AccountingHistoryFixtures.period(db,"Equity verification",today().withDayOfYear(1),today().withDayOfYear(1).plusYears(1).minusDays(1),"admin@fcms.local");
        actor(1);
    }
    long account(String code,String name,String classification,boolean money) {
        long parent=db.queryForObject("select id from gl_accounts where code=?",Long.class,code.substring(0,1)+"00000");
        for(int depth=2;depth<=4;depth++) {
            String next=depth==4?code:code.substring(0,depth)+"0".repeat(6-depth);
            var old=db.queryForList("select id from gl_accounts where code=?",Long.class,next);if(!old.isEmpty()){parent=old.getFirst();continue;}
            var f=new AccountForm();f.setParentId(parent);f.setCode(next);f.setName(name+" "+depth);f.setNormalBalance(classification.equals("ASSET")?"DEBIT":"CREDIT");f.setCashAccount(depth==4&&money);parent=accounts.saveAccount(null,f);
        }return parent;
    }
    VoucherForm form(String kind,String movement) {
        var f=new VoucherForm();f.setEquity(true);f.setEquityChoice(movement);f.setEquityReason("Synthetic equity reason");f.setReference("EQ-"+UUID.randomUUID());f.setParty("Synthetic owner");f.setCashFlow(kind.equals("JOURNAL")?"NONE":"FINANCING");
        var row=f.getRows().getFirst();row.setDescription("Synthetic equity transaction");
        long debit=kind.equals("RECEIPT")?cash:capital,credit=kind.equals("PAYMENT")?cash:reserve;
        for(String side:List.of("DEBIT","CREDIT")){var e=new VoucherForm.Entry();e.setSide(side);e.setAccountId(side.equals("DEBIT")?debit:credit);e.setAmount(new BigDecimal("10.01"));row.getEntries().add(e);}return f;
    }
    void post(long id){actor(2);journals.transition(id,1,"post","Independent equity review");actor(1);}
    @Test @Order(1) void layoutIsReviewedAndCustomNamesAreCaptured() {
        var group=new EquityLayoutForm();group.setName("Synthetic capital");group.setAccounts(List.of(capital));group.setReason("Group capital");
        long proposal=equity.saveItem("groups",0,group);assertEquals(0,equity.layout().revision());assertEquals(proposal,equity.saveItem("groups",0,group));
        assertThrows(IllegalArgumentException.class,()->equity.review(proposal,0,true,"Self review"));
        actor(2);equity.review(proposal,0,true,"Independent group review");actor(1);
        var second=new EquityLayoutForm();second.setRevision(proposal);second.setName("Synthetic reserves");second.setAccounts(List.of(reserve));second.setRetained(true);second.setPosition(2);second.setReason("Group reserves");
        long next=equity.saveItem("groups",1,second);actor(2);equity.review(next,0,true,"Independent group review");actor(1);
        var row=new EquityLayoutForm();row.setRevision(next);row.setName("Profit set aside");row.setNameSw("Faida iliyotengwa");row.setCategory("TRANSFER");row.setReason("Separate reserve transfers");
        layoutRevision=equity.saveItem("movements",0,row);assertEquals(6,equity.options("JOURNAL").size());
        actor(2);equity.review(layoutRevision,0,true,"Independent layout review");actor(1);
        choice=equity.options("JOURNAL").getLast().value();assertEquals("custom-"+layoutRevision+"-0",choice);
        assertEquals(4,equity.options("PAYMENT").size());
        assertThrows(IllegalArgumentException.class,()->equity.saveItem("groups",1,secondWithNewKey(second)));
    }
    EquityLayoutForm secondWithNewKey(EquityLayoutForm f){f.setRequestKey(UUID.randomUUID());return f;}
    @ParameterizedTest @ValueSource(strings={"RECEIPT","PAYMENT","JOURNAL"}) @Order(2)
    void captureIsAtomicIdempotentAndIndependentlyPosted(String kind) {
        var f=form(kind,kind.equals("JOURNAL")?choice:kind.equals("RECEIPT")?"CONTRIBUTION":"DISTRIBUTION");
        assertEquals(new BigDecimal("10.01"),vouchers.preview(kind,f).total());
        long id=vouchers.create(kind,f,true);assertEquals(id,vouchers.create(kind,f,true));
        assertEquals(0,db.queryForObject("select count(*) from gl_equity_reporting where kind='JOURNAL' and target_id=?",Integer.class,id));
        f.setEquityReason("Changed reason");assertThrows(IllegalArgumentException.class,()->vouchers.create(kind,f,true));
        assertThrows(IllegalArgumentException.class,()->journals.transition(id,1,"post","Self post"));post(id);
        assertEquals("APPROVED",db.queryForObject("select state from gl_equity_reporting where kind='JOURNAL' and target_id=?",String.class,id));
        assertNotNull(documents.document(id,Locale.ENGLISH).equity());
        assertTrue(pdf.voucher(documents.document(id,Locale.ENGLISH),Locale.ENGLISH).length>1000);
        if(kind.equals("JOURNAL")) {
            var comparison=statements.comparison("changes-in-equity",today(),today());
            var matrix=comparison.equityMatrix();assertTrue(matrix.current().stream().anyMatch(r->r.key().equals(choice)&&r.name().equals("Profit set aside")));
            var doc=presentation.statement("changes-in-equity",comparison,Locale.ENGLISH);
            assertTrue(doc.toString().contains("Profit set aside"));
            var q=new RegisterQuery();q.setFrom(today());q.setTo(today());
            var drill=drills.accounts("changes-in-equity","matrix-"+choice+"-all",q);assertEquals(2,drill.records().rows().size());assertEquals(0,drill.total().signum());assertEquals("Profit set aside",drill.label());
            var originalLocale=org.springframework.context.i18n.LocaleContextHolder.getLocale();
            try {org.springframework.context.i18n.LocaleContextHolder.setLocale(Locale.forLanguageTag("sw"));assertEquals("Faida iliyotengwa",drills.accounts("changes-in-equity","matrix-"+choice+"-all",q).label());}
            finally {org.springframework.context.i18n.LocaleContextHolder.setLocale(originalLocale);}
        }
        actor(2);long reversal=journals.reverse(id,UUID.randomUUID(),today(),"Reverse synthetic equity");journals.transition(reversal,0,"submit","");
        // FCMS requires a third actor for an independently reviewed reversal.
        assertEquals(equity.captured(id),equity.captured(reversal));actor(1);
    }
    @Test @Order(3) void invalidMovementAndUnauthorizedInputCannotCapture() {
        var f=form("JOURNAL","TRANSFER");f.getRows().getFirst().getEntries().getFirst().setAccountId(cash);
        assertThrows(FieldValidationException.class,()->vouchers.preview("JOURNAL",f));
        f.getRows().getFirst().getEntries().getFirst().setAccountId(income);f.setEquityChoice("CONTRIBUTION");
        assertThrows(FieldValidationException.class,()->vouchers.create("JOURNAL",f,true));
        f.setEquityChoice("EARNINGS_TRANSFER");assertNotNull(vouchers.preview("JOURNAL",f));
        f.setEquityChoice("UNCLASSIFIED");assertThrows(FieldValidationException.class,()->vouchers.preview("JOURNAL",f));
        f.setEquityChoice("TRANSFER");f.setPettyCashExpense(true);assertThrows(FieldValidationException.class,()->vouchers.preview("JOURNAL",f));
        actor(3);assertFalse(equity.canConfigure());assertThrows(org.springframework.security.access.AccessDeniedException.class,()->vouchers.create("JOURNAL",form("JOURNAL","TRANSFER"),true));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->equity.saveItem("groups",0,new EquityLayoutForm()));
    }
    @Test @Order(4) void databaseRejectsPostingWithoutClassificationAndMetadataMutation() {
        long id=vouchers.create("JOURNAL",form("JOURNAL",choice),true);
        assertThrows(org.springframework.dao.DataAccessException.class,()->new TransactionTemplate(transactions).execute(s->{db.update("update gl_journals set state='POSTED',checker_id=?,posted_at=current_timestamp,review_comment='Synthetic bypass',version=version+1 where id=?",checker,id);return null;}));
        assertEquals("SUBMITTED",journals.find(id).state());
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("delete from gl_voucher_equity where journal_id=?",id));
        post(id);
    }
    @Test @Order(5) void renamedRowsDoNotRewriteCapturedVouchersOrStatements() {
        var frozen=form("JOURNAL",choice);long id=vouchers.create("JOURNAL",frozen,true);
        var edit=equity.edit("movements",0,layoutRevision);edit.setName("Renamed movement");edit.setReason("Rename future selections");long next=equity.saveItem("movements",0,edit);
        actor(2);equity.review(next,0,true,"Independent rename");actor(1);
        assertThrows(FieldValidationException.class,()->vouchers.preview("JOURNAL",form("JOURNAL",choice)));
        post(id);assertEquals("Profit set aside",equity.captured(id).name());
        assertEquals(id,vouchers.create("JOURNAL",frozen,true));
        assertEquals("Renamed movement",equity.options("JOURNAL").getLast().classification().name());
    }
    @Test @Order(6) void correctionsRequireIndependentReviewAndKeepLedgerUnchanged() {
        var f=form("JOURNAL",equity.options("JOURNAL").getLast().value());long id=vouchers.create("JOURNAL",f,true);post(id);
        var correction=new EquityMovementForm();correction.setRevision(equity.journalRevision(id));correction.setChoice("ADJUSTMENT");correction.setReason("Correct synthetic reporting");
        String before=db.queryForObject("select string_agg(account_id||':'||debit||':'||credit,',' order by line_number) from gl_lines where journal_id=?",String.class,id);
        long proposal=equity.classify(id,correction);assertEquals(Category.TRANSFER,equity.captured(id).category());
        assertEquals(proposal,equity.classify(id,correction));actor(2);equity.review(proposal,0,true,"Independent correction");actor(1);
        assertEquals(Category.ADJUSTMENT,equity.captured(id).category());assertEquals(before,db.queryForObject("select string_agg(account_id||':'||debit||':'||credit,',' order by line_number) from gl_lines where journal_id=?",String.class,id));
    }
    @Test @Order(8) void concurrentExactRetriesCreateOneProposal() throws Exception {
        var f=equity.edit("movements",0,equity.layout().revision());f.setName("Concurrent name");f.setReason("Synthetic concurrent proposal");
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<Long> save=()->{actor(1);try{start.await();return equity.saveItem("movements",0,f);}finally{SecurityContextHolder.clearContext();}};
            var one=pool.submit(save);var two=pool.submit(save);start.countDown();
            long id=one.get(30,java.util.concurrent.TimeUnit.SECONDS);assertEquals(id,two.get(30,java.util.concurrent.TimeUnit.SECONDS));
            actor(2);equity.review(id,0,false,"Reject synthetic concurrency fixture");actor(1);
        }
    }
    @Test @Order(9) void classificationFailureRollsBackPosting() {
        long id=vouchers.create("JOURNAL",form("JOURNAL","TRANSFER"),true);
        db.execute("create function equity_test_fail() returns trigger language plpgsql as $$ begin if new.kind='JOURNAL' then raise exception 'Synthetic reporting failure'; end if; return new; end; $$");
        db.execute("create trigger equity_test_failure before insert on gl_equity_reporting for each row execute function equity_test_fail()");
        try {actor(2);assertThrows(org.springframework.dao.DataAccessException.class,()->journals.transition(id,1,"post","Synthetic posting failure"));}
        finally {db.execute("drop trigger equity_test_failure on gl_equity_reporting");db.execute("drop function equity_test_fail()");actor(1);}
        assertEquals("SUBMITTED",journals.find(id).state());assertNull(journals.find(id).checkerId());
        assertEquals(0,db.queryForObject("select count(*) from gl_equity_reporting where kind='JOURNAL' and target_id=?",Integer.class,id));
    }
    @Test @Order(10) void groupEditsKeepCustomMovementIdentity() {
        String before=equity.options("JOURNAL").getLast().value();
        var f=equity.edit("groups",0,equity.layout().revision());f.setName("Renamed capital group");f.setReason("Rename group only");
        long id=equity.saveItem("groups",0,f);actor(2);equity.review(id,0,true,"Independent group rename");actor(1);
        assertEquals(before,equity.options("JOURNAL").getLast().value());
        var same=equity.edit("groups",0,id);same.setReason("No change");assertEquals(0,equity.saveItem("groups",0,same));
    }
    @Test @Order(7) void authenticatedJspRoutesRenderBothLanguages() throws Exception {
        var cookies=new CookieManager();cookies.setCookiePolicy(CookiePolicy.ACCEPT_ALL);
        var http=HttpClient.newBuilder().cookieHandler(cookies).followRedirects(HttpClient.Redirect.NORMAL).build();
        String login=get(http,"/login");var matcher=java.util.regex.Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(login);assertTrue(matcher.find());
        var response=http.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/login")).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("email=admin%40fcms.local&password="+URLEncoder.encode(password,java.nio.charset.StandardCharsets.UTF_8)+"&_csrf="+URLEncoder.encode(matcher.group(1),java.nio.charset.StandardCharsets.UTF_8))).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());assertFalse(response.uri().toString().contains("/login"));
        for(String lang:List.of("en","sw"))for(String path:List.of("/accounting/statements/layout","/accounting/statements/movements","/accounting/statements/layout/movements/0?revision="+equity.layout().revision(),"/accounting/vouchers/journals/new","/accounting/vouchers/receipts/new","/accounting/vouchers/payments/new")) {
            String body=get(http,path+(path.contains("?")?"&":"?")+"lang="+lang);assertTrue(body.contains("<html"));assertFalse(body.contains("JasperException"));
            if(path.contains("/vouchers/"))assertTrue(body.contains("value=\"EQUITY\""));
        }
    }
    String get(HttpClient http,String path) throws Exception {
        var response=http.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode(),path+": "+response.body().substring(0,Math.min(500,response.body().length())));return response.body();
    }
}
