package com.foresight.fcms.modules;

import static com.foresight.fcms.shared.time.ApplicationCalendar.today;

import static org.junit.jupiter.api.Assertions.*;

import com.foresight.fcms.finance.ledger.model.LedgerKind;
import com.foresight.fcms.finance.ledger.service.LedgerService;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "fcms.mail.initial-delay=3600000",
            "fcms.mail.interval=3600000",
            "fcms.backup.interval=3600000",
            "spring.autoconfigure.exclude=org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"
        })
@EnabledIfEnvironmentVariable(
        named = "FCMS_TEST_DB_URL",
        matches = "jdbc:postgresql://127.0.0.1:5432/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LedgerReportSnapshotTests {
    private static final String SCHEMA =
            "ledger_report_" + UUID.randomUUID().toString().replace("-", "");
    private static final String MAKER = "ledger-maker@test.invalid",
            STAFF = "ledger-staff@test.invalid";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry p) {
        p.add(
                "spring.datasource.url",
                () -> System.getenv("FCMS_TEST_DB_URL") + "?currentSchema=" + SCHEMA);
        p.add("spring.flyway.schemas", () -> SCHEMA);
        p.add("spring.flyway.default-schema", () -> SCHEMA);
    }

    @Autowired JdbcTemplate db;
    @Autowired LedgerService ledger;
    @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactions;
    @Autowired com.foresight.fcms.accounting.service.JournalService journals;
    long pettyAccount;

    @org.springframework.beans.factory.annotation.Value("${local.server.port}")
    int port;

    void actor(String name) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(name, "", List.of()));
    }

    AccountingHistoryFixtures.LedgerMovement movement(String amount, String description) {
        return new AccountingHistoryFixtures.LedgerMovement(amount, description, "Office");
    }

    @BeforeAll
    void fixtures() {
        OperationalTestClaims.enable(db);
        for (var row : Map.of(MAKER, 1, STAFF, 2).entrySet())
            db.update(
                    "insert into users(first_name,last_name,email,password,status_id,role_id)"
                            + " values ('Ledger','Fixture',?,?,1,?)",
                    row.getKey(),
                    passwords.encode("Verification123!"),
                    row.getValue());
        for (var kind : LedgerKind.values()) {
            actor(MAKER);
            boolean bulk = kind == LedgerKind.BULK;
            var opening = new AccountingHistoryFixtures.LedgerMovement(
                    bulk ? "-100.35" : "100.35", "Ledger facsimile opening", bulk ? "STOCK_PURCHASE" : "Office");
            if (bulk) opening.units = 100;
            AccountingHistoryFixtures.ledgerEntry(db, kind, opening, MAKER);
            var out = new AccountingHistoryFixtures.LedgerMovement(
                    bulk || kind == LedgerKind.INCOME ? "10.10" : "-10.10",
                    "Ledger facsimile correction source", bulk ? "CLIENT_SALE" : "Office");
            if (bulk) out.units = -11;
            long id = AccountingHistoryFixtures.ledgerEntry(db, kind, out, MAKER);
            actor("admin@fcms.local");
            ledger.reverse(kind, id, UUID.randomUUID(), "Ledger facsimile correction");
        }
        actor(MAKER);
        var units = new AccountingHistoryFixtures.LedgerMovement("0.00", "Ledger facsimile unit-only", "STOCK_PURCHASE");
        units.units = 3;
        AccountingHistoryFixtures.ledgerEntry(db, LedgerKind.BULK, units, MAKER);
        pettyAccount = db.queryForObject("insert into gl_accounts(code,name,parent_id,classification,normal_balance,cash_account,depth)"
                + " select '111001','Petty cash',id,'ASSET','DEBIT',true,4 from gl_accounts where code='111000' returning id", Long.class);
        long counter = db.queryForObject("insert into gl_accounts(code,name,parent_id,classification,normal_balance,cash_account,depth)"
                + " select '111002','Synthetic counterpart',id,'ASSET','DEBIT',false,4 from gl_accounts where code='111000' returning id", Long.class);
        AccountingHistoryFixtures.books(db, today().withDayOfYear(1), "ZERO", MAKER, "admin@fcms.local");
        AccountingHistoryFixtures.period(db, "Synthetic report period", today().withDayOfYear(1),
                today().withDayOfYear(1).plusYears(1).minusDays(1), MAKER);
        actor(MAKER);
        var journal = new com.foresight.fcms.accounting.dto.JournalForm();
        journal.setDate(today()); journal.setReference("Ledger facsimile opening");
        journal.setDescription("Ledger facsimile opening"); journal.setCashFlow("OPERATING");
        journal.setEvidenceReference("Synthetic report evidence");
        var debit = new com.foresight.fcms.accounting.dto.JournalLineForm();
        debit.setAccountId(pettyAccount); debit.setDebit(new BigDecimal("100.35"));
        var credit = new com.foresight.fcms.accounting.dto.JournalLineForm();
        credit.setAccountId(counter); credit.setCredit(new BigDecimal("100.35"));
        journal.setLines(List.of(debit, credit));
        long movement = journals.createDraft(journal);
        journals.transition(movement, journals.find(movement).version(), "submit", "");
        actor("admin@fcms.local");
        journals.transition(movement, journals.find(movement).version(), "post", "Independent report review");
    }

    @BeforeEach
    void signIn() {
        actor(MAKER);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @Order(1)
    void exactTotalsAndRecordedUnitBalancesSurviveFiltersAndSorting() {
        var q = new RegisterQuery();
        q.setPage(4);
        q.setSize(10);
        q.setSort("date");
        q.setDirection("asc");
        var source = ledger.reportSnapshot(LedgerKind.BULK, q);
        assertEquals(0, new BigDecimal("10.10").compareTo(source.amountIn()));
        assertEquals(0, new BigDecimal("110.45").compareTo(source.amountOut()));
        assertEquals(114, source.unitsIn());
        assertEquals(11, source.unitsOut());
        assertEquals(103, source.currentUnits());
        assertEquals(0, source.movement().compareTo(source.currentBalance()));
        assertEquals(
                List.of(100L, 89L, 100L, 103L),
                source.rows().stream().map(r -> r.unitBalance()).toList());
        assertEquals(4, q.getPage());
        assertEquals(10, q.getSize());
        q.setSearch("opening");
        q.setFrom(today());
        q.setTo(today());
        var selected = ledger.reportSnapshot(LedgerKind.BULK, q);
        assertEquals(1, selected.rows().size());
        assertEquals(100, selected.unitsIn());
        assertEquals(103, selected.currentUnits());
        assertNotNull(selected.rows().getFirst().reference());
        q.setSearch("absent");
        assertTrue(ledger.reportSnapshot(LedgerKind.BULK, q).rows().isEmpty());
        assertEquals(4, q.getPage());
        assertEquals(10, q.getSize());
    }

    HttpClient browser(String email) throws Exception {
        var cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        var web =
                HttpClient.newBuilder()
                        .cookieHandler(cookies)
                        .connectTimeout(Duration.ofSeconds(15))
                        .build();
        var login =
                web.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/login"))
                                .timeout(Duration.ofSeconds(45))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        var token =
                java.util.regex.Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"")
                        .matcher(login.body());
        assertTrue(token.find());
        var response =
                web.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/login"))
                                .timeout(Duration.ofSeconds(30))
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                "email="
                                                        + URLEncoder.encode(
                                                                email, StandardCharsets.UTF_8)
                                                        + "&password=Verification123!&_csrf="
                                                        + token.group(1)))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(302, response.statusCode());
        assertFalse(response.headers().firstValue("location").orElse("").contains("error"));
        return web;
    }

    @Test
    @Order(2)
    void nativeLocalizedHttpExportsArePdfNoStoreAndCannotBeReadByStaff() throws Exception {
        var web = browser(MAKER);
        var output = Path.of(".verification/ledger-facsimile/http");
        Files.createDirectories(output);
        for (var kind : LedgerKind.values())
            for (String lang : List.of("en", "sw")) {
                var response =
                        web.send(
                                HttpRequest.newBuilder(
                                                URI.create(
                                                        "http://127.0.0.1:"
                                                                + port
                                                                + "/finance/"
                                                                + kind.route
                                                                + "/print.pdf?lang="
                                                                + lang
                                                                + "&search=opening&from="
                                                                + today()))
                                        .timeout(Duration.ofSeconds(45))
                                        .GET()
                                        .build(),
                                HttpResponse.BodyHandlers.ofByteArray());
                if (kind == LedgerKind.INCOME) {
                    assertEquals(410, response.statusCode(), kind + " " + lang);
                    assertEquals(0, response.body().length);
                    continue;
                }
                if (kind == LedgerKind.PETTY) {
                    assertEquals(302, response.statusCode());
                    assertTrue(response.headers().firstValue("cache-control").orElse("").contains("no-store"));
                    URI target = response.uri().resolve(response.headers().firstValue("location").orElseThrow());
                    assertEquals("/accounting/accounts/" + pettyAccount + "/ledger/print.pdf", target.getPath());
                    assertTrue(target.getQuery().contains("from=" + today()));
                    response = web.send(HttpRequest.newBuilder(target).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                }
                assertEquals(200, response.statusCode(), kind + " " + lang);
                assertTrue(
                        response.headers()
                                .firstValue("content-type")
                                .orElse("")
                                .contains("application/pdf"));
                assertTrue(
                        response.headers()
                                .firstValue("cache-control")
                                .orElse("")
                                .contains("no-store"));
                if (kind != LedgerKind.PETTY) assertTrue(
                        response.headers()
                                .firstValue("content-disposition")
                                .orElse("")
                                .contains(kind.route + ".pdf"));
                var reader = new PdfReader(response.body());
                String text = new PdfTextExtractor(reader).getTextFromPage(1);
                assertTrue(text.contains("100.35"));
                assertTrue(text.contains("opening"));
                if (lang.equals("sw")) assertTrue(text.toLowerCase(Locale.ROOT)
                        .contains(kind == LedgerKind.PETTY ? "leja kuu" : "taarifa"));
                assertFalse(text.contains("10.10"));
                reader.close();
                Files.write(output.resolve(kind.route + "-" + lang + ".pdf"), response.body());
            }
        var staff = browser(STAFF);
        for (var kind : LedgerKind.values()) {
            var response =
                    staff.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://127.0.0.1:"
                                                            + port
                                                            + "/finance/"
                                                            + kind.route
                                                            + "/print.pdf"))
                                    .timeout(Duration.ofSeconds(30))
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            assertEquals(kind == LedgerKind.INCOME ? 410 : 403, response.statusCode());
        }
    }

    @Test
    @Order(3)
    void deniedActorsCannotReadRowsOrCountersAndInvalidRangesAreRejected() {
        actor(STAFF);
        assertThrows(
                AccessDeniedException.class,
                () -> ledger.reportSnapshot(LedgerKind.BULK, new RegisterQuery()));
        actor(MAKER);
        var q = new RegisterQuery();
        q.setFrom(today());
        q.setTo(today().minusDays(1));
        assertThrows(
                IllegalArgumentException.class, () -> ledger.reportSnapshot(LedgerKind.INCOME, q));
        assertEquals(0, q.getPage());
        assertEquals(25, q.getSize());
    }

    @Test
    @Order(4)
    void aConcurrentPostingDoesNotMixRowsAndCountersFromTwoSnapshots() {
        var annotation = LedgerService.class.getMethods();
        var method =
                Arrays.stream(annotation)
                        .filter(m -> m.getName().equals("reportSnapshot"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                org.springframework.transaction.annotation.Isolation.REPEATABLE_READ,
                method.getAnnotation(org.springframework.transaction.annotation.Transactional.class)
                        .isolation());
        var tx = new TransactionTemplate(transactions);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var before =
                    tx.execute(
                            status -> {
                                var first =
                                        ledger.reportSnapshot(
                                                LedgerKind.INCOME, new RegisterQuery());
                                try {
                                    executor.submit(
                                                    () -> {
                                                        AccountingHistoryFixtures.ledgerEntry(db, LedgerKind.INCOME,
                                                                movement("0.05", "Concurrent source"), MAKER);
                                                    })
                                            .get(30, TimeUnit.SECONDS);
                                } catch (Exception failure) {
                                    throw new IllegalStateException(failure);
                                }
                                var second =
                                        ledger.reportSnapshot(
                                                LedgerKind.INCOME, new RegisterQuery());
                                assertEquals(first.rows(), second.rows());
                                assertEquals(first.currentBalance(), second.currentBalance());
                                assertEquals(first.amountIn(), second.amountIn());
                                return first.currentBalance();
                            });
            assertNotNull(before);
            var after = ledger.reportSnapshot(LedgerKind.INCOME, new RegisterQuery());
            assertEquals(0, before.add(new BigDecimal("0.05")).compareTo(after.currentBalance()));
            assertEquals(0, after.currentBalance().compareTo(after.movement()));
        }
    }

    @Test
    @Order(5)
    void reportLimitIsExactAndCallerPaginationIsRestoredOnFailure() {
        for (int i = 0; i < 1000; i++)
            AccountingHistoryFixtures.ledgerEntry(db, LedgerKind.INCOME, movement("0.01", "Bound fixture " + i), MAKER);
        var q = new RegisterQuery();
        q.setSearch("Bound fixture");
        q.setPage(8);
        q.setSize(50);
        assertEquals(1000, ledger.reportSnapshot(LedgerKind.INCOME, q).rows().size());
        assertEquals(8, q.getPage());
        assertEquals(50, q.getSize());
        AccountingHistoryFixtures.ledgerEntry(db, LedgerKind.INCOME, movement("0.01", "Bound fixture 1001"), MAKER);
        assertEquals(
                "error.narrowReport",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> ledger.reportSnapshot(LedgerKind.INCOME, q))
                        .getMessage());
        assertEquals(8, q.getPage());
        assertEquals(50, q.getSize());
    }
}
