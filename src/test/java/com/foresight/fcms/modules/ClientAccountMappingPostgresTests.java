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
import org.springframework.test.context.*;
import java.util.*;
import java.util.concurrent.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.regex.Pattern;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "fcms.mail.initial-delay=86400000","fcms.mail.interval=86400000","fcms.backup.interval=86400000",
    "spring.autoconfigure.exclude=org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"})
@EnabledIfEnvironmentVariable(named="FCMS_TEST_DB_URL",matches="jdbc:postgresql://127.0.0.1:5432/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientAccountMappingPostgresTests {
    static final String SCHEMA="client_accounts_"+UUID.randomUUID().toString().replace("-","");
    static final String CLERK="accounts-maker@test.invalid", DIRECTOR="accounts-reviewer@test.invalid",
            SECOND="accounts-second@test.invalid", STAFF="accounts-staff@test.invalid", ADMIN="accounts-admin@test.invalid";
    static final String BASE="/accounting/config/transactions/client-finance";
    @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",()->System.getenv("FCMS_TEST_DB_URL")+"?currentSchema="+SCHEMA);
        p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
    }
    @Autowired JdbcTemplate db;
    @Autowired ClientAccountMappingService mappings;
    @Autowired ActivityTransactionService configuration;
    @Autowired PostingMappingService templates;
    @Autowired com.foresight.fcms.client.saccos.service.SaccosService clients;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @org.springframework.beans.factory.annotation.Value("${local.server.port}") int port;
    long cash,income,expense,tax,credit,activity,receipt,payment,wht,advance;
    void actor(String email) { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(email,"",List.of())); }
    @AfterEach void clear() {SecurityContextHolder.clearContext();}
    long account(String code,String name,String type,String normal,int depth,String parent,boolean money) {
        return db.queryForObject("insert into gl_accounts(code,name,classification,normal_balance,depth,parent_id,cash_account) select ?,?,?,?,?,id,? from gl_accounts where code=? returning id",
                Long.class,code,name,type,normal,depth,money,parent);
    }
    @BeforeAll void fixtures() {
        for(var entry:Map.of(CLERK,"Accounts Clerk",DIRECTOR,"Director",SECOND,"Director",STAFF,"Staff",ADMIN,"Administrator").entrySet())
            db.update("insert into users(first_name,last_name,email,password,status_id,role_id) select 'Synthetic',?,?,?,1,role_id from roles where role_name=?",
                    entry.getValue(),entry.getKey(),passwords.encode("Verification123!"),entry.getValue());
        cash=account("111001","Synthetic bank","ASSET","DEBIT",4,"111000",true);
        tax=account("111002","Synthetic tax withheld","ASSET","DEBIT",4,"111000",false);
        account("510000","Synthetic revenue","INCOME","CREDIT",2,"500000",false);
        account("511000","Synthetic fees","INCOME","CREDIT",3,"510000",false);
        income=account("511001","Synthetic fee income","INCOME","CREDIT",4,"511000",false);
        account("410000","Synthetic expenses","EXPENSE","DEBIT",2,"400000",false);
        account("411000","Synthetic service expenses","EXPENSE","DEBIT",3,"410000",false);
        expense=account("411001","Synthetic programmer cost","EXPENSE","DEBIT",4,"411000",false);
        account("211000","Synthetic credit group","LIABILITY","CREDIT",3,"210000",false);
        credit=account("211001","Synthetic client credit","LIABILITY","CREDIT",4,"211000",false);
        actor(CLERK);var a=new ActivityForm();a.setName("Synthetic client account setup");activity=configuration.createActivity(a);
        receipt=template("Synthetic annual receipt","RECEIPT",cash,income);
        payment=template("Synthetic programmer payment","PAYMENT",expense,cash);
        wht=template("Synthetic WHT","JOURNAL",tax,income);
        advance=template("Synthetic advance","RECEIPT",cash,credit);
    }
    long template(String name,String kind,long debit,long credit) {
        actor(CLERK);var f=new TransactionConfigForm();f.setActivityId(activity);f.setName(name);f.setVoucherKind(kind);
        f.setCashFlow(kind.equals("JOURNAL")?"NONE":"OPERATING");f.setPolicyReference("Synthetic account configuration");
        var rule=new PostingMappingForm.RuleForm();rule.setDebitAccountId(debit);rule.setCreditAccountId(credit);f.getRules().add(rule);
        long id=configuration.createTransaction(f);var p=templates.latest(id).orElseThrow();actor(DIRECTOR);
        configuration.reviewTemplate(id,p.id(),p.version(),configuration.transaction(id).version(),"approve","Independent template review");return id;
    }
    ClientAccountMappingForm form(String category,String field,long transaction) {
        var f=new ClientAccountMappingForm();f.setCategory(category);f.setField(field);f.setTransactionId(transaction);f.setReason("Synthetic allocation evidence");return f;
    }
    ClientAccountReviewForm decision(long version) {var f=new ClientAccountReviewForm();f.setVersion(version);f.setReason("Independent allocation review");return f;}
    @Test void everyCategoryUsesApplicableFieldsAndConfigurationNeverPostsOrChangesClientAmounts() {
        actor(CLERK);long before=db.queryForObject("select count(*) from gl_journals",Long.class);
        for(String category:List.of("saccos","amcos","unions","microfinance","others")) {
            var f=form(category,"CASH",receipt);long id=mappings.propose(f);
            assertEquals(id,mappings.propose(f));var proposed=mappings.find(id);
            assertEquals("PENDING",proposed.state());assertNotNull(proposed.templateId());
            f.setReason("Changed retry");assertThrows(IllegalArgumentException.class,()->mappings.propose(f));
            actor(DIRECTOR);mappings.review(id,decision(0),"approve");assertEquals("APPROVED",mappings.find(id).state());actor(CLERK);
            assertTrue(mappings.register(category,new RegisterQuery()).rows().stream().allMatch(r->r.category().equals(category)));
        }
        assertFalse(ClientAccountField.fields("amcos").contains(ClientAccountField.WHT));
        assertFalse(ClientAccountField.fields("amcos").contains(ClientAccountField.COMMISSION));
        assertFalse(ClientAccountField.fields("others").contains(ClientAccountField.BACKUP));
        for(var entry:Map.of("WHT",wht,"CREDIT",advance).entrySet()) {
            actor(CLERK);long allocation=mappings.propose(form("unions",entry.getKey(),entry.getValue()));
            assertTrue(mappings.choices("unions",entry.getKey(),"",0).items().stream().anyMatch(c->c.id()==entry.getValue()));
            actor(DIRECTOR);mappings.review(allocation,decision(0),"approve");
            assertEquals("APPROVED",mappings.find(allocation).state());
        }
        actor(CLERK);
        long client=db.queryForObject("insert into saccos(saccos_name,region,annual_fee,amount,withholding_tax,programmer_cost,financial_year_id,client_status_id) values ('Synthetic retained amounts','Synthetic',1000,475,25,80,1,1) returning id",Long.class);
        var edit=clients.formFor(client);edit.setAmount(new BigDecimal("500.00"));clients.updateSaccos(client,edit,null);
        assertEquals(0,new BigDecimal("500.00").compareTo(clients.formFor(client).getAmount()));
        assertEquals(before,db.queryForObject("select count(*) from gl_journals",Long.class));
        assertEquals(0,db.queryForObject("select count(*) from gl_client_finance_operations",Integer.class));
        assertEquals(0,db.queryForObject("select count(*) from client_finance_balances",Integer.class));
    }
    @Test void permissionsIndependenceValidationAndImmutableHistoryAreEnforced() {
        actor(STAFF);assertThrows(AccessDeniedException.class,()->mappings.register("saccos",new RegisterQuery()));
        actor("admin@fcms.local");assertThrows(AccessDeniedException.class,()->mappings.propose(form("saccos","TRAINING",receipt)));
        actor(DIRECTOR);assertThrows(AccessDeniedException.class,()->mappings.propose(form("saccos","TRAINING",receipt)));
        actor(CLERK);
        assertThrows(FieldValidationException.class,()->mappings.propose(form("amcos","WHT",wht)));
        assertThrows(FieldValidationException.class,()->mappings.propose(form("unions","WHT",receipt)));
        assertThrows(FieldValidationException.class,()->mappings.propose(form("unions","PROGRAMMER",receipt)));
        long id=mappings.propose(form("unions","PROGRAMMER",payment));
        assertThrows(AccessDeniedException.class,()->mappings.review(id,decision(0),"approve"));
        long maker=db.queryForObject("select id from users where email=?",Long.class,CLERK);
        db.update("insert into user_claims(user_id,claim) values (?,'client.accounts.review')",maker);
        try {assertThrows(IllegalArgumentException.class,()->mappings.review(id,decision(0),"approve"));}
        finally {db.update("delete from user_claims where user_id=? and claim='client.accounts.review'",maker);}
        actor(DIRECTOR);var blank=decision(0);blank.setReason(" ");
        assertThrows(jakarta.validation.ConstraintViolationException.class,()->mappings.review(id,blank,"approve"));
        mappings.review(id,decision(0),"reject");
        assertEquals("REJECTED",mappings.find(id).state());
        assertThrows(org.springframework.dao.OptimisticLockingFailureException.class,()->mappings.review(id,decision(0),"approve"));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("delete from gl_client_finance_mappings where id=?",id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("update gl_client_finance_mappings set reason='rewrite' where id=?",id));
        assertEquals(1,db.queryForObject("select count(*) from audit_events where action='client.accounts.reject' and resource_id=?",Integer.class,id));
    }
    @Test void replacementRetainsOriginalApprovalAndCompetingReviewPostsOnlyOneDecision() throws Exception {
        actor(CLERK);long original=mappings.propose(form("saccos","TRAINING",receipt));actor(DIRECTOR);mappings.review(original,decision(0),"approve");
        var originalApproval=mappings.find(original);
        actor(CLERK);var replacement=form("saccos","TRAINING",receipt);long id=mappings.propose(replacement);
        assertThrows(FieldValidationException.class,()->mappings.propose(form("saccos","TRAINING",receipt)));
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            var futures=new ArrayList<Future<Boolean>>();
            for(String reviewer:List.of(DIRECTOR,SECOND))futures.add(pool.submit(()->{actor(reviewer);start.await();try {
                mappings.review(id,decision(0),"approve");return true;
            } catch(org.springframework.dao.OptimisticLockingFailureException e) {return false;}
            finally {SecurityContextHolder.clearContext();}}));
            start.countDown();int success=0;for(var result:futures)if(result.get(20,TimeUnit.SECONDS))success++;
            assertEquals(1,success);
        } finally {pool.shutdownNow();}
        actor(CLERK);assertEquals("RETIRED",mappings.find(original).state());
        assertEquals(originalApproval.reviewReason(),mappings.find(original).reviewReason());
        assertEquals(originalApproval.checker(),mappings.find(original).checker());
        assertEquals(originalApproval.reviewedAt(),mappings.find(original).reviewedAt());
        assertEquals("APPROVED",mappings.find(id).state());
        assertEquals(1,db.queryForObject("select count(*) from gl_client_finance_mappings where category='saccos' and field='TRAINING' and state='APPROVED'",Integer.class));
        assertEquals(1,db.queryForObject("select count(*) from audit_events where action='client.accounts.approve' and resource_id=?",Integer.class,id));
    }
    @Test void staleTemplateMustBeRejectedAndResubmitted() {
        actor(CLERK);long transaction=template("Synthetic changing template","RECEIPT",cash,income);
        actor(CLERK);long id=mappings.propose(form("saccos","INSTALL",transaction));
        var f=new TransactionTemplateForm();f.setVersion(configuration.transaction(transaction).version());f.setVoucherKind("RECEIPT");
        f.setCashFlow("OPERATING");f.setPolicyReference("Synthetic revision");var r=new PostingMappingForm.RuleForm();r.setDebitAccountId(cash);r.setCreditAccountId(income);f.getRules().add(r);
        long template=configuration.saveTemplate(transaction,f);actor(DIRECTOR);
        var p=templates.latest(transaction).orElseThrow();configuration.reviewTemplate(transaction,template,p.version(),configuration.transaction(transaction).version(),"approve","Independent revision review");
        assertThrows(FieldValidationException.class,()->mappings.review(id,decision(0),"approve"));
        assertEquals("PENDING",mappings.find(id).state());mappings.review(id,decision(0),"reject");
    }
    String field(String html,String name) {
        var m=Pattern.compile("name=\""+name+"\"[^>]*value=\"([^\"]*)\"").matcher(html);
        assertTrue(m.find(),name);return m.group(1);
    }
    HttpClient browser(String email) throws Exception {
        var web=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).connectTimeout(Duration.ofSeconds(10)).build();
        var login=get(web,"/login");var signedIn=post(web,"/login",Map.of("email",email,"password","Verification123!","_csrf",field(login.body(),"_csrf")));
        assertEquals(302,signedIn.statusCode());assertFalse(signedIn.headers().firstValue("location").orElse("").contains("error"));return web;
    }
    HttpResponse<String> get(HttpClient web,String path) throws Exception {
        return web.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(45)).GET().build(),HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> post(HttpClient web,String path,Map<String,String> values) throws Exception {
        String body=values.entrySet().stream().map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(java.util.stream.Collectors.joining("&"));
        return web.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(45)).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void nativeScreensEnforceCsrfRetainFieldsAndDeliverOneDestinationNotice() throws Exception {
        var web=browser(CLERK);var create=get(web,BASE+"/new?category=others&field=TRAINING&lang=sw");assertEquals(200,create.statusCode());
        var enhancedForm=Pattern.compile("<([a-z]+)\\b[^>]*class=\"([^\"]*)\"").matcher(create.body());
        boolean formBound=false;
        while(enhancedForm.find())if(Arrays.asList(enhancedForm.group(2).split("\\s+")).contains("fcms-form")) {
            assertEquals("form",enhancedForm.group(1),"The shared initializer must bind a real form");formBound=true;break;
        }
        assertTrue(formBound);
        var breadcrumbs=Pattern.compile("<nav class=\"erp-page-path\"[\\s\\S]*?</nav>").matcher(create.body());
        assertTrue(breadcrumbs.find());assertTrue(breadcrumbs.group().contains("href=\"/accounting/config/transactions\""));
        assertTrue(breadcrumbs.group().contains(BASE+"?category=others"));
        var choiceUrl=Pattern.compile("data-choice-url=\"([^\"]*client-finance/choices[^\"]*)\"").matcher(create.body());
        assertTrue(choiceUrl.find());String lookup=choiceUrl.group(1).replace("&amp;","&");
        assertTrue(URI.create(lookup).getQuery().contains("&field=TRAINING"));
        var lookupResponse=get(web,lookup);assertEquals(200,lookupResponse.statusCode());
        assertTrue(lookupResponse.headers().firstValue("content-type").orElse("").contains("application/json"));
        assertTrue(Pattern.compile("\"id\"\\s*:\\s*"+receipt+"\\b").matcher(lookupResponse.body()).find());
        var values=new HashMap<>(Map.of("category","others","field","TRAINING","transactionId",Long.toString(receipt),"reason","Synthetic native allocation","requestKey",field(create.body(),"requestKey")));
        assertEquals(403,post(web,BASE,values).statusCode());values.put("_csrf",field(create.body(),"_csrf"));
        values.put("reason","");var invalid=post(web,BASE,values);assertEquals(200,invalid.statusCode());
        assertTrue(invalid.body().contains("reason.errors"));assertTrue(invalid.body().contains(values.get("requestKey")));
        values.put("reason","Synthetic native allocation");var saved=post(web,BASE,values);
        assertEquals(BASE,URI.create(saved.headers().firstValue("location").orElseThrow()).getPath());
        String resource=CreationFeedback.follow(web,saved);long id=Long.parseLong(resource.substring(resource.lastIndexOf('/')+1));
        assertEquals(resource,CreationFeedback.follow(web,post(web,BASE,values)));
        assertFalse(get(web,BASE+"?category=others&saved=true").body().contains("data-resource-notice"));
        var director=browser(DIRECTOR);var detail=get(director,resource);assertEquals(200,detail.statusCode());
        var reviewBreadcrumbs=Pattern.compile("<nav class=\"erp-page-path\"[\\s\\S]*?</nav>").matcher(detail.body());
        assertTrue(reviewBreadcrumbs.find());assertFalse(reviewBreadcrumbs.group().contains("href=\"/accounting/config/transactions\""));
        assertTrue(detail.body().contains("/actions/approve"));assertTrue(detail.body().contains("Synthetic native allocation"));
        var review=new HashMap<>(Map.of("version","0","reason","Independent native review"));
        assertEquals(403,post(director,resource+"/actions/approve",review).statusCode());
        review.put("_csrf",field(detail.body(),"_csrf"));review.put("reason","");
        assertEquals(200,post(director,resource+"/actions/reject",review).statusCode());review.put("reason","Independent native review");
        CreationFeedback.follow(director,post(director,resource+"/actions/reject",review));
        actor(CLERK);assertEquals("REJECTED",mappings.find(id).state());
        assertEquals(403,get(browser(STAFF),BASE).statusCode());assertEquals(403,get(browser(ADMIN),BASE).statusCode());
        for(String route:List.of("/clients/saccos/1/finance","/clients/amcos/1/finance","/clients/unions/1/finance","/clients/microfinance/1/finance","/clients/others/1/finance","/clients/saccos/archive"))
            assertEquals(404,get(web,route).statusCode(),route);
    }
}
