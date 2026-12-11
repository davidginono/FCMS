package com.foresight.fcms.modules;

import static org.junit.jupiter.api.Assertions.*;
import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.accounting.service.*;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.shared.validation.FieldValidationException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "fcms.mail.initial-delay=3600000", "fcms.mail.interval=3600000", "fcms.backup.interval=3600000",
    "fcms.petty-cash.account-code=", "spring.datasource.hikari.maximum-pool-size=5",
    "spring.autoconfigure.exclude=org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"
})
@EnabledIfEnvironmentVariable(named="FCMS_TEST_DB_URL", matches="jdbc:postgresql://127.0.0.1:5432/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PettyCashPostgresTests {
    static final String SCHEMA="petty_cash_"+UUID.randomUUID().toString().replace("-", "");
    static final String MAKER="petty-maker@test.invalid", CHECKER="petty-checker@test.invalid",
            THIRD="petty-third@test.invalid", STAFF="petty-staff@test.invalid";
    static final LocalDate TODAY=com.foresight.fcms.shared.time.ApplicationCalendar.today();
    static final LocalDate OPENING=TODAY.minusDays(20);
    @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",()->System.getenv("FCMS_TEST_DB_URL")+"?currentSchema="+SCHEMA);
        p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
    }
    @Autowired JdbcTemplate db;
    @Autowired PettyCashService cashbook;
    @Autowired AccountingService accounting;
    @Autowired VoucherService vouchers;
    @Autowired JournalService journals;
    @Autowired StatementService statements;
    @Autowired PasswordEncoder passwords;
    @org.springframework.beans.factory.annotation.Value("${local.server.port}") int port;
    long petty,bank,expense,equity;

    void actor(String email) { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(email,"",List.of())); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    long account(String code,String name,String parent,String classification,boolean money,int depth) {
        return db.queryForObject("insert into gl_accounts(code,name,parent_id,classification,normal_balance,cash_account,depth)"
                + " select ?,?,id,?,?,?,? from gl_accounts where code=? returning id",Long.class,
                code,name,classification,classification.equals("EQUITY")?"CREDIT":"DEBIT",money,depth,parent);
    }
    @BeforeAll void fixtures() {
        OperationalTestClaims.enable(db);
        for(String email:List.of(MAKER,CHECKER,THIRD,STAFF))db.update("insert into users(first_name,last_name,email,password,status_id,role_id) values ('Petty','Fixture',?,?,1,?)",
                email,passwords.encode("Verification123!"),email.equals(STAFF)?2:1);
        petty=account("111001","Petty cash","111000","ASSET",true,4);
        bank=account("111002","Bank","111000","ASSET",true,4);
        account("410000","Operating expenses","400000","EXPENSE",false,2);
        account("411000","Office expenses","410000","EXPENSE",false,3);
        expense=account("411001","Stationery","411000","EXPENSE",false,4);
        account("310000","Capital","300000","EQUITY",false,2);
        account("311000","Owner capital","310000","EQUITY",false,3);
        equity=account("311001","Opening capital","311000","EQUITY",false,4);
        AccountingHistoryFixtures.books(db,OPENING,"JOURNAL",MAKER,CHECKER);
        AccountingHistoryFixtures.period(db,"Cashbook verification",OPENING,TODAY,MAKER);
        actor(MAKER);
        var opening=new JournalForm();opening.setKind("OPENING");opening.setDate(OPENING);
        opening.setReference("Cashbook opening");opening.setDescription("Synthetic opening");opening.setEvidenceReference("Synthetic evidence");
        opening.setLines(List.of(line(petty,"2000.00",true),line(bank,"2000.00",true),line(equity,"4000.00",false)));
        long id=journals.createDraft(opening);post(id,MAKER,CHECKER);
        System.out.println("PETTY_SCHEMA="+SCHEMA);
    }
    JournalLineForm line(long account,String amount,boolean debit) {
        var l=new JournalLineForm();l.setAccountId(account);if(debit)l.setDebit(new BigDecimal(amount));else l.setCredit(new BigDecimal(amount));return l;
    }
    void post(long id,String maker,String checker) {
        actor(maker);var j=journals.find(id);journals.transition(id,j.version(),"submit","");
        actor(checker);j=journals.find(id);journals.transition(id,j.version(),"post","Independent review");
    }
    VoucherForm payment(String amount,LocalDate date,boolean contextual) {
        var f=new VoucherForm();f.setPettyCashExpense(contextual);f.setDate(date);f.setParty("Synthetic supplier");
        f.setReference(UUID.randomUUID().toString());f.setCashFlow("OPERATING");f.setMoneyAccountId(petty);
        var r=f.getRows().getFirst();r.setDescription("Stationery <script>unsafe()</script>");r.setAmount(new BigDecimal(amount));
        var d=new VoucherForm.Entry();d.setSide("DEBIT");d.setAccountId(expense);d.setAmount(new BigDecimal(amount));
        var c=new VoucherForm.Entry();c.setSide("CREDIT");c.setAccountId(petty);c.setAmount(new BigDecimal(amount));
        r.getEntries().addAll(List.of(d,c));return f;
    }
    void same(String expected,BigDecimal actual) { assertEquals(0,new BigDecimal(expected).compareTo(actual)); }
    RegisterQuery query(String status) {var q=new RegisterQuery();q.setStatus(status);q.setFrom(OPENING);q.setTo(TODAY);q.setSort("date");q.setDirection("asc");return q;}

    @Test @Order(1) void postedGlBalancesSplitPaymentsReversalsAndFiltersAgreeWithTheAccountLedger() {
        actor(MAKER);var payment=payment("100.00",TODAY.minusDays(3),true);
        long paid=vouchers.create("PAYMENT",payment,true);
        assertEquals(paid,vouchers.create("PAYMENT",payment,true));
        actor(CHECKER);journals.transition(paid,journals.find(paid).version(),"post","Expense checked");
        actor(MAKER);same("1900.00",cashbook.workspace(query("EXPENSES")).balances().current());
        var funding=new JournalForm();funding.setDate(TODAY.minusDays(2));funding.setReference("Funding");funding.setDescription("Transfer from bank");funding.setEvidenceReference("Synthetic evidence");funding.setCashFlow("INTERNAL");funding.setLines(List.of(line(petty,"200.00",true),line(bank,"200.00",false)));
        long funded=journals.createDraft(funding);post(funded,MAKER,CHECKER);
        actor(MAKER);var split=payment("60.00",TODAY.minusDays(1),false);
        split.getRows().getFirst().getEntries().get(1).setAmount(new BigDecimal("30.00"));
        var bankCredit=new VoucherForm.Entry();bankCredit.setSide("CREDIT");bankCredit.setAccountId(bank);bankCredit.setAmount(new BigDecimal("30.00"));split.getRows().getFirst().getEntries().add(bankCredit);
        var other=payment("40.00",TODAY.minusDays(1),false).getRows().getFirst();other.getEntries().get(1).setAccountId(bank);split.getRows().add(other);
        long splitId=vouchers.create("PAYMENT",split,true);actor(CHECKER);journals.transition(splitId,journals.find(splitId).version(),"post","Split checked");
        actor(MAKER);vouchers.create("PAYMENT",payment("25.00",TODAY,false),false);vouchers.create("PAYMENT",payment("70.00",TODAY,true),true);
        actor(CHECKER);long reversal=journals.reverse(paid,UUID.randomUUID(),TODAY,"Supplier refund");post(reversal,CHECKER,THIRD);
        actor(MAKER);var q=query("MOVEMENTS");q.setFrom(TODAY.minusDays(2));q.setTo(TODAY.minusDays(1));
        var book=cashbook.workspace(q);same("1900.00",book.balances().opening());same("2070.00",book.balances().closing());same("2170.00",book.balances().current());
        assertEquals(2,book.records().rows().size());same("2100.00",book.records().rows().getFirst().balance());same("2070.00",book.records().rows().getLast().balance());
        var ledger=statements.ledger(petty,q);same("2070.00",ledger.closing());
        q.setSearch("Stationery");q.setSize(10);book=cashbook.workspace(q);assertEquals(1,book.records().rows().size());same("2070.00",book.records().rows().getFirst().balance());same("1900.00",book.balances().opening());
        var expenses=cashbook.workspace(query("EXPENSES"));assertEquals(3,expenses.records().rows().size());same("30.00",expenses.records().rows().stream().map(PettyCashService.Movement::paid).reduce(BigDecimal.ZERO,BigDecimal::add));
        assertEquals(1,expenses.records().rows().stream().filter(r->r.journalId()==splitId).count());
        same("30.00",expenses.records().rows().stream().filter(r->r.journalId()==splitId).findFirst().orElseThrow().paid());
        same("-100.00",expenses.records().rows().stream().filter(r->r.journalId()==reversal).findFirst().orElseThrow().paid());
        for(String key:List.of("date","number","reference","party","accounts","description","kind","paid","debit","credit","balance"))for(String direction:List.of("asc","desc")){var sort=query("MOVEMENTS");sort.setSort(key);sort.setDirection(direction);assertFalse(cashbook.workspace(sort).records().rows().isEmpty());}
    }

    @Test @Order(2) void accountSelectionValidationAndPermissionChecksFailClosed() {
        actor(MAKER);assertEquals(petty,cashbook.expenseAccount().id());
        AccountingHistoryFixtures.ledgerEntry(db, com.foresight.fcms.finance.ledger.model.LedgerKind.PETTY,
                new AccountingHistoryFixtures.LedgerMovement("1.00", "Historical petty source", "Historical"), MAKER);
        assertEquals(1,cashbook.workspace(query("MOVEMENTS")).historyPending());
        same("2170.00",cashbook.workspace(query("MOVEMENTS")).balances().current());
        var invalid=payment("10.00",TODAY,true);invalid.getRows().getFirst().getEntries().getFirst().setAccountId(equity);
        assertThrows(FieldValidationException.class,()->vouchers.preview("PAYMENT",invalid));
        var wrongCash=payment("10.00",TODAY,true);wrongCash.getRows().getFirst().getEntries().get(1).setAccountId(bank);
        assertThrows(FieldValidationException.class,()->vouchers.preview("PAYMENT",wrongCash));
        var genericAdvance=payment("10.00",TODAY,false);genericAdvance.getRows().getFirst().getEntries().getFirst().setAccountId(equity);
        assertThrows(FieldValidationException.class,()->vouchers.preview("PAYMENT",genericAdvance));
        assertTrue(vouchers.accounts("",0,"EXPENSE").items().stream().allMatch(a->a.id()==expense));
        assertEquals(petty,vouchers.accounts("",0,"PETTY").items().getFirst().id());
        var ambiguous=account("111003","Petty cash","111000","ASSET",true,4);
        assertTrue(cashbook.account().isEmpty());assertNull(cashbook.workspace(query("EXPENSES")).balances());
        assertEquals(petty,new PettyCashService(db,accessService,accounting,"111001").account().orElseThrow().id());
        long ambiguousPayment=vouchers.create("PAYMENT",payment("1.00",TODAY,false),true);
        actor(CHECKER);
        assertEquals("petty.accountUnavailable",assertThrows(IllegalArgumentException.class,
                ()->journals.transition(ambiguousPayment,journals.find(ambiguousPayment).version(),"post","Ambiguous account rejected")).getMessage());
        assertEquals("SUBMITTED",journals.find(ambiguousPayment).state());
        actor(MAKER);
        db.update("update gl_accounts set name='Other cash',version=version+1 where id=?",ambiguous);
        var badDates=query("MOVEMENTS");badDates.setFrom(TODAY.plusDays(1));assertThrows(IllegalArgumentException.class,()->cashbook.workspace(badDates));
        actor(STAFF);assertThrows(AccessDeniedException.class,()->cashbook.workspace(query("MOVEMENTS")));
        db.update("insert into user_claims(user_id,claim) select id,'finance.read' from users where email=? on conflict do nothing",STAFF);
        assertThrows(AccessDeniedException.class,()->cashbook.workspace(query("MOVEMENTS")));
    }
    @Autowired com.foresight.fcms.auth.service.AccessService accessService;

    static String token(String html,String name) {
        var m=Pattern.compile("<input[^>]*name=\""+Pattern.quote(name)+"\"[^>]*value=\"([^\"]*)\"").matcher(html);
        assertTrue(m.find(),name);return m.group(1);
    }
    HttpResponse<String> get(HttpClient web,String path)throws Exception{return web.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port).resolve(path)).GET().build(),HttpResponse.BodyHandlers.ofString());}
    HttpResponse<String> send(HttpClient web,String path,Map<String,String> fields)throws Exception {
        String body=fields.entrySet().stream().map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(java.util.stream.Collectors.joining("&"));
        return web.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    HttpClient browser(String email)throws Exception {
        var web=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).followRedirects(HttpClient.Redirect.NEVER).build();
        var login=get(web,"/login");assertEquals(302,send(web,"/login",Map.of("email",email,"password","Verification123!","_csrf",token(login.body(),"_csrf"))).statusCode());return web;
    }
    @Test @Order(3) void nativeCreateUsesTheSharedPaymentFormAndDestinationFlashWithoutPostingEarly()throws Exception {
        var web=browser(MAKER);var home=get(web,"/finance/petty-cash");assertEquals(200,home.statusCode());assertTrue(home.body().contains("pettyCashExpense=true"));assertFalse(home.body().contains("operation=DEPOSIT"));assertTrue(home.body().contains("2170.00")||home.body().contains("2,170.00"));
        assertFalse(get(web,"/finance/petty-cash?saved=true&created=true").body().contains("data-resource-notice"));
        assertEquals(410,get(web,"/finance/petty-cash/new?operation=DEPOSIT").statusCode());
        assertEquals(410,send(web,"/finance/petty-cash",Map.of("_csrf",token(home.body(),"_csrf"))).statusCode());
        String path="/accounting/vouchers/payments";var create=get(web,path+"/new?pettyCashExpense=true");assertEquals(200,create.statusCode());
        assertTrue(create.body().contains("data-petty-account=\""+petty+"\""));
        var values=new HashMap<String,String>();values.put("requestKey",token(create.body(),"requestKey"));values.put("pettyCashExpense","true");values.put("moneyAccountId",String.valueOf(petty));values.put("date",TODAY.toString());values.put("party","Petty supplier");values.put("reference","petty-native-"+UUID.randomUUID());values.put("cashFlow","OPERATING");values.put("rows[0].description","Retained native expense");
        values.put("rows[0].entries[0].side","DEBIT");values.put("rows[0].entries[0].accountId",String.valueOf(expense));values.put("rows[0].entries[0].amount","12.34");values.put("rows[0].entries[1].side","CREDIT");values.put("rows[0].entries[1].accountId",String.valueOf(petty));values.put("rows[0].entries[1].amount","12.34");values.put("action","submit");
        assertEquals(403,send(web,path,values).statusCode());values.put("_csrf",token(create.body(),"_csrf"));
        values.put("rows[0].entries[0].accountId",String.valueOf(equity));var invalid=send(web,path,values);assertEquals(200,invalid.statusCode());assertTrue(invalid.body().contains("entry-account-0-0-error"));assertTrue(invalid.body().contains(values.get("reference")));assertTrue(invalid.body().contains(values.get("requestKey")));
        values.put("rows[0].entries[0].accountId",String.valueOf(expense));var saved=send(web,path,values);assertEquals(302,saved.statusCode());var destination=saved.headers().firstValue("location").orElseThrow();assertEquals(path,URI.create(destination).getPath());
        assertTrue(get(web,destination).body().contains("data-resource-notice"));assertFalse(get(web,destination).body().contains("data-resource-notice"));
        var movements=get(web,"/finance/petty-cash?status=MOVEMENTS");assertEquals(200,movements.statusCode());assertFalse(movements.body().contains("<script>unsafe()</script>"));assertTrue(movements.body().contains("&lt;script&gt;"));
        var print=get(web,"/finance/petty-cash/print.pdf?from="+OPENING+"&to="+TODAY);assertEquals(302,print.statusCode());assertTrue(print.headers().firstValue("location").orElseThrow().contains("/accounting/accounts/"+petty+"/ledger/print.pdf"));
        assertEquals(403,get(browser(STAFF),"/finance/petty-cash").statusCode());
        actor(MAKER);same("2170.00",cashbook.workspace(query("EXPENSES")).balances().current());
    }

    @Test @Order(4) void concurrentGlPaymentsCannotOverdrawTheDesignatedAccount()throws Exception {
        actor(MAKER);var available=cashbook.workspace(query("MOVEMENTS")).balances().current();
        String amount=available.multiply(new BigDecimal("0.75")).setScale(2,java.math.RoundingMode.DOWN).toPlainString();
        long first=vouchers.create("PAYMENT",payment(amount,TODAY,true),true),second=vouchers.create("PAYMENT",payment(amount,TODAY,true),true);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var results=new ArrayList<Future<Boolean>>();
            for(long id:List.of(first,second))results.add(pool.submit(()->{actor(CHECKER);start.await();try{journals.transition(id,journals.find(id).version(),"post","Concurrent independent check");return true;}catch(IllegalArgumentException e){assertEquals("error.insufficient",e.getMessage());return false;}finally{SecurityContextHolder.clearContext();}}));
            start.countDown();int posted=0;for(var result:results)if(result.get(30,TimeUnit.SECONDS))posted++;assertEquals(1,posted);
        }
        actor(MAKER);same(available.subtract(new BigDecimal(amount)).toPlainString(),cashbook.workspace(query("MOVEMENTS")).balances().current());
        assertEquals(1,db.queryForObject("select count(*) from gl_journals where id in (?,?) and state='SUBMITTED'",Integer.class,first,second));
    }
}
