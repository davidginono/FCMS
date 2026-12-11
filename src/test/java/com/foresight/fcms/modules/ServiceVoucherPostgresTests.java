package com.foresight.fcms.modules;

import static com.foresight.fcms.shared.time.ApplicationCalendar.today;
import static org.junit.jupiter.api.Assertions.*;

import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.accounting.service.*;
import com.foresight.fcms.client.dto.ClientProfileForm;
import com.foresight.fcms.client.service.ClientProfileService;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import com.foresight.fcms.report.service.ServiceCollectionReport;
import com.foresight.fcms.report.service.ServiceCollectionReport.Query;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "fcms.mail.initial-delay=86400000", "fcms.mail.interval=86400000", "fcms.backup.interval=86400000"})
@EnabledIfEnvironmentVariable(named = "FCMS_TEST_DB_URL",
        matches = "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ServiceVoucherPostgresTests {
    private static final String SCHEMA = "service_vouchers_" + UUID.randomUUID().toString().replace("-","");
    private static final String MAKER = "admin@fcms.local";
    private static final String REVIEWER = "service-reviewer@test.invalid";
    private static final String REVERSER = "service-reverser@test.invalid";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> System.getenv("FCMS_TEST_DB_URL") + "?currentSchema=" + SCHEMA);
        p.add("spring.flyway.schemas", () -> SCHEMA);
        p.add("spring.flyway.default-schema", () -> SCHEMA);
    }

    @Autowired JdbcTemplate db;
    @Autowired ClientProfileService profiles;
    @Autowired ActivityTransactionService configuration;
    @Autowired PostingMappingService mappings;
    @Autowired JournalService journals;
    @Autowired AccountReportingService reporting;
    @Autowired VoucherService vouchers;
    @Autowired ServiceVoucherService serviceVouchers;
    @Autowired SmsStockAdjustmentService sms;

    long makerId, year, fee, credit, bulk, chargeTemplate, receiptTemplate, creditTemplate, purchaseTemplate, saleTemplate;
    String client;

    @BeforeAll
    void fixtures() {
        OperationalTestClaims.enable(db);
        makerId = db.queryForObject("select id from users where email=?",Long.class,MAKER);
        for (String actor : List.of(REVIEWER,REVERSER))
            db.update("insert into users(first_name,last_name,email,password,status_id,role_id)"
                    + " select 'Service','Fixture',?,password,1,1 from users where id=?",actor,makerId);
        AccountingHistoryFixtures.books(db,today().withDayOfYear(1),"ZERO",MAKER,REVIEWER);
        AccountingHistoryFixtures.period(db,"Service verification",today().withDayOfYear(1),
                today().withDayOfYear(1).plusYears(1).minusDays(1),MAKER);
        year = db.queryForObject("insert into financial_year(fyear) values (?) on conflict(fyear) do update set fyear=excluded.fyear returning id",
                Long.class,Integer.toString(today().getYear()));
        long money = account("111091","Verification cash","ASSET",4,"111000",true);
        long receivables = account("112000","Verification receivables","ASSET",3,"110000",false);
        assertTrue(receivables > 0);
        long control = account("112001","Verification Training receivable","ASSET",4,"112000",false);
        account("510000","Verification earned revenue","INCOME",2,"500000",false);
        account("511000","Verification service revenue","INCOME",3,"510000",false);
        long income = account("511001","Verification Training revenue","INCOME",4,"511000",false);
        account("211000","Verification client liabilities","LIABILITY",3,"210000",false);
        long liability = account("211001","Verification client credit","LIABILITY",4,"211000",false);
        account("410000","Verification expenses","EXPENSE",2,"400000",false);
        account("411000","Verification SMS expenses","EXPENSE",3,"410000",false);
        long expense = account("411001","Verification stock purchases","EXPENSE",4,"411000",false);

        actor(MAKER);
        var form = new ClientProfileForm();
        form.setName("Service Test Client");
        form.setEntryDate(today());
        form.setRegion("Test Region");
        form.setMemberCount(24);
        form.setContactEmail("client@test.invalid");
        long id = profiles.save("saccos",null,form,null).id();
        assertEquals("SAC-" + id,profiles.find("saccos",id).number());
        client = "saccos:" + id;
        fee = activity("Training","FEE",control);
        credit = activity("Client credit","CREDIT",null);
        bulk = activity("Bulk SMS","SMS",null);
        chargeTemplate = template(fee,"Expected training fee","JOURNAL",control,income);
        receiptTemplate = template(fee,"Training settlement","RECEIPT",money,control);
        creditTemplate = template(credit,"Unapplied credit","RECEIPT",money,liability);
        purchaseTemplate = template(bulk,"Stock purchase","PAYMENT",expense,money);
        saleTemplate = template(bulk,"Client sale","RECEIPT",money,income);
    }

    @AfterEach void clearActor() { SecurityContextHolder.clearContext(); }

    @Test
    void postedChargesSettlementsCreditAndReversalsReportExactAmounts() {
        actor(MAKER);
        var charge = form("JOURNAL",fee,chargeTemplate,"100.00");
        long chargeId = vouchers.create("JOURNAL",charge,true);
        assertTrue(serviceVouchers.openBalances(List.of(fee), year, client, today()).isEmpty());
        post(chargeId);
        assertEquals(0, new BigDecimal("100.00").compareTo(balance(client).outstanding()));

        actor(MAKER);
        var partial = form("RECEIPT",fee,receiptTemplate,"35.12");
        post(vouchers.create("RECEIPT",partial,true));
        assertEquals(0, new BigDecimal("64.88").compareTo(balance(client).outstanding()));
        actor(MAKER);
        var excess = form("RECEIPT",fee,receiptTemplate,"65.00");
        assertThrows(FieldValidationException.class,() -> vouchers.preview("RECEIPT",excess));
        var finalReceipt = form("RECEIPT",fee,receiptTemplate,"64.88");
        finalReceipt.getRows().add(row(credit,creditTemplate,"20.00"));
        long settlement = vouchers.create("RECEIPT",finalReceipt,true);
        assertEquals(settlement,vouchers.create("RECEIPT",finalReceipt,true));
        assertEquals(List.of(fee,credit),vouchers.rows(settlement).stream().map(VoucherService.Row::activityId).toList());
        post(settlement);
        var paid = balance(client);
        assertEquals(0,new BigDecimal("100.00").compareTo(paid.received()));
        assertEquals(0,paid.outstanding().signum());

        actor(REVERSER);
        long reversal = journals.reverse(settlement,UUID.randomUUID(),today(),"Synthetic reversal");
        journals.transition(reversal,0,"submit","");
        post(reversal);
        var reopened = balance(client);
        assertEquals(0,new BigDecimal("64.88").compareTo(reopened.outstanding()));
    }

    @Test
    void smsPurchasesSalesAdjustmentsAndCompetingSalesUseOneBalance() throws Exception {
        actor(MAKER);
        var purchase = form("PAYMENT",bulk,purchaseTemplate,"15.00");
        purchase.setClientKey("");
        purchase.getRows().getFirst().setSmsUnits(12);
        long pending = vouchers.create("PAYMENT",purchase,true);
        assertEquals(0,stock());
        post(pending);
        assertEquals(12,stock());
        actor(MAKER);
        var sale = form("RECEIPT",bulk,saleTemplate,"18.00");
        sale.getRows().getFirst().setSmsUnits(7);
        post(vouchers.create("RECEIPT",sale,true));
        assertEquals(5,stock());
        actor(MAKER);
        var tooMany = form("RECEIPT",bulk,saleTemplate,"20.00");
        tooMany.getRows().getFirst().setSmsUnits(6);
        long pendingSale = vouchers.create("RECEIPT",tooMany,true);
        assertThrows(DataAccessException.class,() -> post(pendingSale));
        assertEquals(5,stock());
        actor(MAKER);
        long unitsOnly = sms.submit(today(),"Unit count","Verification count",2,UUID.randomUUID(),null);
        assertThrows(IllegalArgumentException.class,() -> sms.review(unitsOnly,true,"Same maker"));
        actor(REVIEWER);
        sms.review(unitsOnly,true,"Independent verification");
        assertEquals(7,stock());
        assertEquals(3,db.queryForObject("select count(*) from fcms_bulk_sms_register",Integer.class));
        actor(MAKER);
        var first = form("RECEIPT", bulk, saleTemplate, "10.00");
        var second = form("RECEIPT", bulk, saleTemplate, "10.00");
        first.getRows().getFirst().setSmsUnits(6);
        second.getRows().getFirst().setSmsUnits(6);
        long firstId = vouchers.create("RECEIPT", first, true);
        long secondId = vouchers.create("RECEIPT", second, true);
        assertOnlyOneCanPost(firstId, secondId, "Insufficient SMS units");
        assertEquals(1, stock());
    }

    @Test
    void concurrentReceiptReviewCannotOverpayTheSameReceivable() throws Exception {
        actor(MAKER);
        var profile = new ClientProfileForm();
        profile.setName("Competing Receipt Client");
        profile.setEntryDate(today());
        profile.setRegion("Test Region");
        String customer = "saccos:" + profiles.save("saccos",null,profile,null).id();
        var charge = form("JOURNAL",fee,chargeTemplate,"100.00");
        charge.setClientKey(customer);
        post(vouchers.create("JOURNAL",charge,true));
        actor(MAKER);
        var first = form("RECEIPT",fee,receiptTemplate,"60.00");
        first.setClientKey(customer);
        var second = form("RECEIPT",fee,receiptTemplate,"60.00");
        second.setClientKey(customer);
        long firstId = vouchers.create("RECEIPT",first,true);
        long secondId = vouchers.create("RECEIPT",second,true);
        assertOnlyOneCanPost(firstId, secondId, "posted receivable");
        var remaining = balance(customer);
        assertEquals(0,new BigDecimal("40.00").compareTo(remaining.outstanding()));
    }

    @Autowired com.foresight.fcms.catalog.CatalogService catalog;

    @Test
    void catalogRegistersSortByTheDisplayedNameInEachLanguage() {
        actor(MAKER);
        db.update("""
                insert into fcms_catalog(kind,name_en,name_sw,slug,prefix) values
                ('SERVICE','Register test A','Jaribio Z',null,null),
                ('SERVICE','Register test Z','Jaribio A',null,null),
                ('TYPE','Register test A','Jaribio Z','register-test-a','RTA'),
                ('TYPE','Register test Z','Jaribio A','register-test-z','RTZ')
                """);
        var query = new com.foresight.fcms.shared.dto.RegisterQuery();
        query.setSearch("Register test");
        query.setSort("name");
        var sw = Locale.forLanguageTag("sw-TZ");
        for (String kind : List.of("TYPE", "SERVICE")) {
            query.setDirection("asc");
            assertEquals(List.of("Register test A","Register test Z"), catalog.list(kind,query,Locale.ENGLISH)
                    .rows().stream().map(row -> row.label(Locale.ENGLISH)).toList());
            assertEquals(List.of("Jaribio A","Jaribio Z"), catalog.list(kind,query,sw)
                    .rows().stream().map(row -> row.label(sw)).toList());
            query.setDirection("desc");
            assertEquals(List.of("Jaribio Z","Jaribio A"), catalog.list(kind,query,sw)
                    .rows().stream().map(row -> row.label(sw)).toList());
        }
    }
    @Autowired com.foresight.fcms.report.service.ServiceCollectionReport collections;

    @Test
    void catalogAdministrationDoesNotGrantAccountingConfigurationOrReportAccess() {
        long role=db.queryForObject("insert into roles(role_name) values ('Catalog-only fixture') returning role_id",Long.class);
        db.update("insert into role_claims(role_id,claim) values (?,'workspace.admin'),(?,'catalog.manage')",role,role);
        String operator="catalog-only@test.invalid";
        db.update("insert into users(first_name,last_name,email,password,status_id,role_id) select 'Catalog','Fixture',?,password,1,? from users where id=?",operator,role,makerId);
        actor(operator);
        var form=new com.foresight.fcms.catalog.CatalogForm();
        form.setNameEn("Verification subscription");form.setNameSw("Jaribio");
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->catalog.save("SERVICE",null,form));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->collections.run(
                new Query(1L,today(),"","","","",0),
                java.util.Locale.ENGLISH,false));
    }

    private com.foresight.fcms.catalog.CatalogForm.FieldRow field(String name,long account) {
        var row=new com.foresight.fcms.catalog.CatalogForm.FieldRow();
        row.setNameEn(name); row.setNameSw(name); row.setAccountId(account);
        return row;
    }

    @Test
    void twoServiceFieldsUseSeparateBalancesAndOneReceiptHasTwoCashFlowCategories() {
        actor(MAKER);
        var type=catalog.type("saccos");
        var setup=new com.foresight.fcms.catalog.CatalogForm();
        setup.setNameEn("Field ledger verification");setup.setNameSw("Huduma za majaribio");
        setup.setTypeIds(List.of(type.id()));
        long receivable1=account("112021","First control","ASSET",4,"112000",false);
        long receivable2=account("112022","Second control","ASSET",4,"112000",false);
        long cash=db.queryForObject("select id from gl_accounts where code='111091'",Long.class);
        long income=db.queryForObject("select id from gl_accounts where code='511001'",Long.class);
        long group=db.queryForObject("select id from gl_accounts where code='111000'",Long.class);
        setup.setFields(List.of(field("Installation",receivable1),field("Support",receivable2),field("Revenue",income)));
        setup.getFields().get(2).setFeeReceivable(true);
        assertThrows(FieldValidationException.class,()->catalog.save("SERVICE",null,setup));
        setup.getFields().get(2).setFeeReceivable(false);
        setup.getFields().getFirst().setMainFee(true);
        assertThrows(FieldValidationException.class,()->catalog.save("SERVICE",null,setup));
        for(var field:setup.getFields().subList(0,2)) {
            field.setFeeReceivable(true);
            field.setMainFee(true);
        }
        long service=catalog.save("SERVICE",null,setup);
        assertEquals(service,catalog.save("SERVICE",null,setup));
        long serviceActivity=catalog.primaryActivity(service).orElseThrow().id();
        assertEquals(setup.getNameEn(),configuration.activity(serviceActivity).name());
        assertEquals(3,catalog.serviceFields(service).size());
        setup.getFields().get(0).setNameEn("Different");
        assertThrows(FieldValidationException.class,()->catalog.save("SERVICE",null,setup));
        setup.getFields().get(0).setNameEn("Installation");
        long charge1=template(serviceActivity,"First charge","JOURNAL",receivable1,income);
        actor(MAKER);long charge2=template(serviceActivity,"Second charge","JOURNAL",receivable2,income);
        actor(MAKER);long collect1=template(serviceActivity,"First receipt","RECEIPT",group,receivable1);
        actor(MAKER);long collect2=template(serviceActivity,"Second receipt","RECEIPT",group,receivable2);
        approveCashFlow(receivable1,"OPERATING");
        approveCashFlow(receivable2,"INVESTING");

        actor(MAKER);
        var charge=form("JOURNAL",serviceActivity,charge1,"300");charge.setChartFlow(true);
        var otherCharge=row(serviceActivity,charge2,"600");
        charge.getRows().add(otherCharge);
        charge.setFinancialYearId(null);
        post(vouchers.create("JOURNAL",charge,true));
        actor(MAKER);
        var receipt=form("RECEIPT",serviceActivity,collect1,"180");receipt.setChartFlow(true);
        receipt.getRows().add(row(serviceActivity,collect2,"400"));
        receipt.setFinancialYearId(null);
        assertThrows(FieldValidationException.class,()->vouchers.preview("RECEIPT",receipt));
        for(var row:receipt.getRows()) row.setCashAccountId(cash);
        receipt.getRows().get(0).setAmount(new BigDecimal("301"));
        assertThrows(FieldValidationException.class,()->vouchers.preview("RECEIPT",receipt));
        receipt.getRows().get(0).setAmount(new BigDecimal("180"));
        long receiptId=vouchers.create("RECEIPT",receipt,true);
        assertEquals(receiptId,vouchers.create("RECEIPT",receipt,true));
        post(receiptId);
        assertEquals("MIXED",db.queryForObject("select cash_flow from gl_journals where id=?",String.class,receiptId));
        assertEquals(List.of("INVESTING:400.00","OPERATING:180.00"),db.queryForList("""
            select cash_flow||':'||amount from fcms_posted_voucher_cash_allocations where journal_id=? order by cash_flow
            """,String.class,receiptId));
        assertEquals(List.of(new BigDecimal("120.00"),new BigDecimal("200.00")),db.queryForList("""
            select sum(expected-received) from gl_service_fee_movements
            where activity_id=? group by financial_field_id order by financial_field_id
            """,BigDecimal.class,serviceActivity));
        var query=new Query(service,today(),"saccos","Test Region","partialStatus",client,0);
        var fieldReport=collections.run(query,Locale.ENGLISH,false);
        assertEquals(1,fieldReport.rows().size());
        assertEquals(2,fieldReport.fees().size());
        assertEquals(List.of("Installation","Support"),fieldReport.fees().stream().map(ServiceCollectionReport.Fee::name).toList());
        assertEquals(0,new BigDecimal("320.00").compareTo(fieldReport.totals().stream()
                .map(ServiceCollectionReport.Amount::outstanding).reduce(BigDecimal.ZERO,BigDecimal::add)));
        assertEquals(2,collections.movements(query,fieldReport.fees().getFirst().id(),Locale.ENGLISH).size());
        assertTrue(collections.run(new Query(service,today().minusDays(1),"","","unpaidStatus",client,0),
                Locale.ENGLISH,false).rows().getFirst().amounts().stream().allMatch(a->a.billed().signum()==0));
        assertEquals(List.of(new BigDecimal("120.00"),new BigDecimal("200.00")),db.queryForList("""
            select sum(l.debit-l.credit) from gl_lines l join gl_journals j on j.id=l.journal_id
            where j.state='POSTED' and l.account_id in (?,?) group by l.account_id order by l.account_id
            """,BigDecimal.class,receivable1,receivable2));
        actor(MAKER);
        assertEquals(2,catalog.ledger(service,new com.foresight.fcms.shared.dto.RegisterQuery()).rows().size());
        assertEquals(2,catalog.reconcile(service).size());
        assertTrue(catalog.reconcile(service).stream().allMatch(r->r.difference().signum()==0));
        setup.setRevision(catalog.get(service).revision());
        setup.setFields(setup.getFields().subList(1,3));
        assertThrows(FieldValidationException.class,()->catalog.save("SERVICE",service,setup));
        actor(REVERSER);
        long reversal=journals.reverse(receiptId,UUID.randomUUID(),today(),"Verify mixed cash reversal");
        journals.transition(reversal,0,"submit","");
        post(reversal);
        assertEquals(0,db.queryForObject("""
            select sum(amount) from fcms_posted_voucher_cash_allocations where journal_id in (?,?)
            """,BigDecimal.class,receiptId,reversal).signum());
        actor(MAKER);
        assertTrue(collections.run(query,Locale.ENGLISH,false).rows().isEmpty());
        assertEquals("unpaidStatus",collections.run(new Query(service,today(),"","","",client,0),Locale.ENGLISH,false)
                .rows().getFirst().status());
    }

    @Test
    void serviceReceivablesAreIsolatedAcrossClientsAndCollectOnlyOnce() throws Exception {
        actor(MAKER);
        var other=new ClientProfileForm();
        other.setName("Second service client"); other.setRegion("Test"); other.setEntryDate(today());
        var second="saccos:"+profiles.save("saccos",null,other,null).id();
        var form=new com.foresight.fcms.catalog.CatalogForm();
        form.setNameEn("Running service");form.setNameSw("Huduma ya salio");
        form.setTypeIds(List.of(catalog.type("saccos").id()));
        var control=account("112035","Running balance","ASSET",4,"112000",false);
        var income=account("511035","Running revenue","INCOME",4,"511000",false);
        var expense=account("411035","Running cost","EXPENSE",4,"411000",false);
        var bank=account("111035","Second bank","ASSET",4,"111000",true);
        long group=db.queryForObject("select id from gl_accounts where code='111000'",Long.class);
        form.setFields(List.of(field("Running fee",control),field("Revenue",income),field("Expenses",expense)));
        var unbilled=field("Extra fee",account("112036","Extra control","ASSET",4,"112000",false));
        form.setFields(new java.util.ArrayList<>(form.getFields()));
        form.getFields().add(unbilled);
        long service=catalog.save("SERVICE",null,form);
        var all=new Query(service,today(),"","","","",0);
        assertThrows(ServiceCollectionReport.SetupRequired.class,()->collections.run(all,Locale.ENGLISH,false));
        assertEquals("missingFees",collections.options(all,Locale.ENGLISH).service().issue());
        form.setRevision(catalog.get(service).revision());
        form.getFields().getFirst().setFeeReceivable(true);
        unbilled.setFeeReceivable(true);
        catalog.save("SERVICE",service,form);
        assertEquals("missingMain",collections.options(all,Locale.ENGLISH).service().issue());
        form.setRevision(catalog.get(service).revision());
        form.getFields().getFirst().setMainFee(true);
        unbilled.setMainFee(true);
        catalog.save("SERVICE",service,form);
        assertTrue(collections.list(new com.foresight.fcms.shared.dto.RegisterQuery(),Locale.ENGLISH).rows()
                .stream().anyMatch(s->s.id()==service && s.ready()));
        assertTrue(collections.run(all,Locale.ENGLISH,false).rows().stream().anyMatch(c->c.key().equals(second)
                && c.status().equals("unpaidStatus")));
        assertThrows(IllegalArgumentException.class,()->collections.run(
                new Query(service,today(),"amcos","","","",0),Locale.ENGLISH,false));
        long activity=catalog.primaryActivity(service).orElseThrow().id();
        long bill=template(activity,"Running charge","JOURNAL",control,income);
        long collect=template(activity,"Running receipt","RECEIPT",group,control);
        long pay=template(activity,"Running payment","PAYMENT",expense,group);
        for(String key:List.of(client,second,client)) {
            actor(MAKER);
            var charge=form("JOURNAL",activity,bill,"50");charge.setClientKey(key);charge.setFinancialYearId(null);
            post(vouchers.create("JOURNAL",charge,true));
        }
        actor(MAKER);
        var payment=form("PAYMENT",activity,pay,"15");
        payment.getRows().getFirst().setCashAccountId(bank);
        post(vouchers.create("PAYMENT",payment,true));
        actor(MAKER);
        var first=form("RECEIPT",activity,collect,"60");
        first.getRows().getFirst().setCashAccountId(bank);
        first.setClientKey(second);
        assertThrows(FieldValidationException.class,()->vouchers.preview("RECEIPT",first));
        first.setClientKey(client);
        var competing=form("RECEIPT",activity,collect,"60");
        competing.getRows().getFirst().setCashAccountId(bank);
        assertOnlyOneCanPost(vouchers.create("RECEIPT",first,true),vouchers.create("RECEIPT",competing,true),"posted receivable");
        actor(MAKER);
        var recon=catalog.reconcile(service).getFirst();
        assertEquals(0,recon.difference().signum());
        assertEquals(0,new BigDecimal("90").compareTo(recon.general()));
        var rows=catalog.ledger(service,new com.foresight.fcms.shared.dto.RegisterQuery()).rows();
        assertEquals(3,rows.size());
        assertEquals(0,new BigDecimal("15").compareTo(rows.stream().map(com.foresight.fcms.catalog.CatalogService.ClientBalance::costs).reduce(BigDecimal.ZERO,BigDecimal::add)));
        var single=new Query(service,today(),"","","",client,0);
        assertEquals(4,collections.movements(single,null,Locale.ENGLISH).size());
        assertEquals(0,new BigDecimal("40").compareTo(collections.run(single,Locale.ENGLISH,false)
                .totals().getFirst().outstanding()));
        var settle=form("RECEIPT",activity,collect,"40");
        settle.getRows().getFirst().setCashAccountId(bank);
        post(vouchers.create("RECEIPT",settle,true));
        actor(MAKER);
        assertEquals("partialStatus",collections.run(single,Locale.ENGLISH,false).rows().getFirst().status());
        form.setRevision(catalog.get(service).revision());
        unbilled.setMainFee(false);
        catalog.save("SERVICE",service,form);
        var paid=collections.run(single,Locale.ENGLISH,true);
        assertEquals("paidStatus",paid.rows().getFirst().status());
        assertEquals(2,paid.fees().size());
        assertEquals(0,new BigDecimal("100").compareTo(paid.totals().getFirst().paid()));
    }

    private void approveCashFlow(long account,String flow) {
        actor(MAKER);
        var edit=reporting.setup(account,null).form();
        edit.setCashFlow(flow);edit.setReason("Cash-flow fixture");
        long id=reporting.propose(account,edit);
        actor(REVIEWER);
        var revision=reporting.details(account,id).revision();
        var decision=new ReportingDecisionForm();
        decision.setVersion(revision.version());decision.setAction("approve");decision.setReason("Independent fixture review");
        reporting.decide(account,id,decision);
    }

    private void assertOnlyOneCanPost(long firstId, long secondId, String rejection) throws Exception {
        var ready = new java.util.concurrent.CyclicBarrier(2);
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var reviews = List.of(firstId,secondId).stream().map(id -> workers.submit(() -> {
                try {
                    ready.await(10,java.util.concurrent.TimeUnit.SECONDS);
                    post(id);
                    return true;
                } catch (DataAccessException conflict) {
                    assertTrue(conflict.getMostSpecificCause().getMessage().contains(rejection));
                    return false;
                } finally {
                    clearActor();
                }
            })).toList();
            assertNotEquals(reviews.getFirst().get(20,java.util.concurrent.TimeUnit.SECONDS),
                    reviews.getLast().get(20,java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    private ServiceVoucherService.Balance balance(String clientKey) {
        actor(MAKER);
        return serviceVouchers.openBalances(List.of(fee), year, clientKey, today()).get(fee);
    }

    private long stock() { return db.queryForObject("select units from ledger_accounts where kind='BULK'",Long.class); }

    private void actor(String email) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(email,"",List.of()));
    }

    private void post(long id) {
        actor(REVIEWER);
        journals.transition(id,1,"post","Independent service verification");
    }

    private long account(String code,String name,String classification,int depth,String parent,boolean cash) {
        String side = List.of("ASSET","EXPENSE").contains(classification) ? "DEBIT" : "CREDIT";
        return db.queryForObject("""
                insert into gl_accounts(code,name,classification,normal_balance,depth,parent_id,cash_account,created_by)
                select ?,?,?,?,?,id,?,? from gl_accounts where code=? returning id
                """,Long.class,code,name,classification,side,depth,cash,makerId,parent);
    }

    private long activity(String name,String mode,Long control) {
        var form = new ActivityForm();
        form.setName(name);
        form.setClientMode(mode);
        form.setReceivableAccountId(control);
        return configuration.createActivity(form);
    }

    private long template(long activity,String name,String kind,long debit,long credit) {
        actor(MAKER);
        var form = new TransactionConfigForm();
        form.setActivityId(activity);
        form.setName(name);
        form.setVoucherKind(kind);
        form.setCashFlow(kind.equals("JOURNAL") ? "NONE" : "OPERATING");
        form.setPolicyReference("Synthetic policy");
        var rule = new PostingMappingForm.RuleForm();
        rule.setDebitAccountId(debit);
        rule.setCreditAccountId(credit);
        form.getRules().add(rule);
        long id = configuration.createTransaction(form);
        var pending = mappings.latest(id).orElseThrow();
        actor(REVIEWER);
        configuration.reviewTemplate(id,pending.id(),pending.version(),configuration.transaction(id).version(),
                "approve","Independent synthetic review");
        return pending.id();
    }

    private VoucherForm form(String kind,long activity,long mapping,String amount) {
        var form = new VoucherForm();
        form.setDate(today());
        form.setReference("SERVICE-" + UUID.randomUUID());
        form.setParty("Synthetic party");
        form.setClientKey(client);
        form.setActivityId(activity);
        form.setFinancialYearId(year);
        form.setCashFlow(kind.equals("JOURNAL") ? "NONE" : "OPERATING");
        form.getRows().set(0,row(activity,mapping,amount));
        return form;
    }

    private VoucherForm.Row row(long activity,long mapping,String amount) {
        var row = new VoucherForm.Row();
        row.setActivityId(activity);
        row.setMappingId(mapping);
        row.setAmount(new BigDecimal(amount));
        return row;
    }
}
