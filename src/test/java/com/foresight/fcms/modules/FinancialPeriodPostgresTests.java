package com.foresight.fcms.modules;

import com.foresight.fcms.accounting.dto.FinancialPeriodForm;
import com.foresight.fcms.accounting.service.FinancialPeriodService;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "FCMS_TEST_DB_URL", matches = "jdbc:postgresql://127.0.0.1:5432/fcms_codex_verify_.*")
class FinancialPeriodPostgresTests {
    private static final String SCHEMA = "periods_" + UUID.randomUUID().toString().replace("-", "");
    private static final String ADMIN = "admin@fcms.local";
    private static final String BASE = "/accounting/config/periods";
    private static final String CALCULATOR = "/accounting/depreciation";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("FCMS_TEST_DB_URL") + "?currentSchema=" + SCHEMA);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("fcms.backup.interval", () -> "3600000");
        registry.add("fcms.mail.interval", () -> "3600000");
    }

    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate db;
    @Autowired FinancialPeriodService periods;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;

    @AfterEach
    void clearActor() { SecurityContextHolder.clearContext(); }

    @Test
    void overlappingDraftsCompeteAtOpeningAndOnlyOneGuardCommits() throws Exception {
        grantOffice();
        actAsAdmin();
        var request = form("Concurrent first", "2111-01-01", "2111-04-30");
        long first = periods.create(request).id();
        var replay = periods.create(request);
        assertFalse(replay.created());
        assertEquals(first, replay.id());
        request.setName("Changed retry");
        assertThrows(IllegalArgumentException.class, () -> periods.create(request));
        long second = periods.create(form("Concurrent second", "2111-04-30", "2111-08-31")).id();
        assertTrue(periods.valuationPeriod(second).isEmpty());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstResult = executor.submit(() -> openAtOnce(first, start));
            var secondResult = executor.submit(() -> openAtOnce(second, start));
            start.countDown();
            assertNotEquals(firstResult.get(20, TimeUnit.SECONDS), secondResult.get(20, TimeUnit.SECONDS));
        }
        assertEquals(1, db.queryForObject("select count(*) from finance_gl_period_guards where period_id in (?,?)",
                Integer.class, first, second));
        long draft = periods.find(first).state().equals("DRAFT") ? first : second;
        var update = form("Moved draft", "2112-01-01", "2112-12-31");
        update.setVersion(0L);
        assertTrue(periods.edit(draft, update));
        assertThrows(OptimisticLockingFailureException.class, () -> periods.edit(draft, update));
        periods.transition(draft, 1L, false, "Activate amended dates");
        assertEquals(LocalDate.of(2112, 12, 31), periods.valuationPeriod(draft).orElseThrow().endsOn());
        assertThrows(DataAccessException.class, () -> db.update("update gl_periods set ends_on=ends_on+1 where id=?", draft));
    }

    @Test
    void closureRequiresItsClaimAndCoverageAndLocksTheLastDay() throws Exception {
        grantOffice();
        actAsAdmin();
        var past = ApplicationCalendar.today().minusYears(3);
        var request = form("Closing verification", past.withDayOfYear(1).toString(), past.withDayOfYear(31).toString());
        long id = periods.create(request).id();
        periods.transition(id, 0L, false, "Open verification dates");
        assertThrows(AccessDeniedException.class, () -> periods.transition(id, 1L, true, "Attempt without close claim"));
        grant("accounting.period.close");
        long future = periods.create(form("Future close check", "2140-01-01", "2140-12-31")).id();
        periods.transition(future, 0L, false, "Enable future dates");
        assertEquals("period.error.tooEarly", assertThrows(IllegalArgumentException.class,
                () -> periods.transition(future, 1L, true, "Attempt on an unelapsed period")).getMessage());
        assertEquals("P6502", state(assertThrows(DataAccessException.class,
                () -> periods.transition(id, 1L, true, "Try before books are approved"))));
        assertEquals("OPEN", periods.find(id).state());
        assertFalse(db.queryForObject("select closed from finance_gl_period_guards where period_id=?", Boolean.class, id));

        long reviewerRole = db.queryForObject("select min(role_id) from roles", Long.class);
        String checker = "period-checker@test.invalid";
        db.update("insert into users(first_name,last_name,email,password,role_id,status_id) values ('Period','Checker',?,'fixture',?,1)",
                checker, reviewerRole);
        AccountingHistoryFixtures.books(db, request.getStartsOn(), "ZERO", ADMIN, checker);
        long draftJournal = db.queryForObject("""
                insert into gl_journals(kind, reference, description, evidence_reference, effective_date, period_id,
                    cash_flow, state, maker_id, request_key, payload_hash)
                select 'JOURNAL','Period test','Pending evidence','Test',?,?,'NONE','DRAFT',id,?,? from users where email=?
                returning id
                """, Long.class, request.getEndsOn(), id, UUID.randomUUID(), "0".repeat(64), ADMIN);
        assertEquals("P6501", state(assertThrows(DataAccessException.class,
                () -> periods.transition(id, 1L, true, "Resolve journals first"))));
        db.update("update gl_journals set state='CANCELLED' where id=?", draftJournal);
        closeAfterInFlightSource(id, request.getEndsOn());
        assertEquals("CLOSED", periods.find(id).state());
        assertTrue(db.queryForObject("select closed from finance_gl_period_guards where period_id=?", Boolean.class, id));
        assertThrows(DataAccessException.class, () -> db.queryForList("select fcms_finance_require_open_date(?)", request.getEndsOn()));
        assertDoesNotThrow(() -> db.queryForList("select fcms_finance_require_open_date(?)", request.getEndsOn().plusDays(1)));
        assertThrows(OptimisticLockingFailureException.class, () -> periods.transition(id, 2L, false, "Try to reopen"));
        assertEquals(1, db.queryForObject("select count(*) from audit_events where resource='gl_periods' and resource_id=?"
                + " and action='accounting.period.close' and correlation_id is not null", Integer.class, id));

        var next = form("Incomplete source coverage", request.getEndsOn().plusDays(1).toString(), request.getEndsOn().plusMonths(1).toString());
        long incomplete = periods.create(next).id();
        periods.transition(incomplete, 0L, false, "Open following dates");
        var source = new AccountingHistoryFixtures.LedgerMovement("2.30", "Unposted synthetic source", "Period test");
        source.date = next.getEndsOn();
        AccountingHistoryFixtures.ledgerEntry(db, "INCOME", source, ADMIN);
        assertEquals("P6503", state(assertThrows(DataAccessException.class,
                () -> periods.transition(incomplete, 1L, true, "Try before posting the source"))));
        assertEquals("OPEN", periods.find(incomplete).state());
        assertFalse(db.queryForObject("select closed from finance_gl_period_guards where period_id=?", Boolean.class, incomplete));
    }

    @Test
    void migrationKeepsPeriodIdentityDatesAndJournalsAndLeavesCloseUnassigned() {
        String schema = "period_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        var source = new DriverManagerDataSource(System.getenv("FCMS_TEST_DB_URL") + "?currentSchema=" + schema,
                System.getenv("FCMS_DB_USERNAME"), System.getenv("FCMS_DB_PASSWORD"));
        var previous = new JdbcTemplate(source);
        Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("64").load().migrate();
        long id = AccountingHistoryFixtures.period(previous, "Retained period", LocalDate.of(2020, 1, 1), LocalDate.of(2020, 12, 31), ADMIN);
        long journal = previous.queryForObject("""
                insert into gl_journals(kind, reference, description, evidence_reference, effective_date, period_id,
                    cash_flow, state, maker_id, request_key, payload_hash)
                select 'JOURNAL','Retained','Historical period link','Test','2020-12-31',?,'NONE','DRAFT',id,?,? from users where email=?
                returning id
                """, Long.class, id, UUID.randomUUID(), "0".repeat(64), ADMIN);
        Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load().migrate();
        assertEquals(id, previous.queryForObject("select period_id from gl_journals where id=?", Long.class, journal));
        assertEquals("OPEN", previous.queryForObject("select state from gl_periods where id=?", String.class, id));
        assertEquals(1, previous.queryForObject("select count(*) from claims where name='accounting.period.close'", Integer.class));
        assertEquals(0, previous.queryForObject("select count(*) from role_claims where claim='accounting.period.close'", Integer.class));
        assertEquals(0, previous.queryForObject("select count(*) from user_claims where claim='accounting.period.close'", Integer.class));
    }

    @Test
    void nativeHttpFlowRendersLocalizedFormsAndPreviewWithGuardedPost() throws Exception {
        grantOffice();
        var client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        assertEquals(302, send(client, BASE, null).statusCode());
        var login = send(client, "/login", null);
        var signedIn = send(client, "/login", Map.of("email", ADMIN, "password", "ChangeMe123!", "_csrf", csrf(login)));
        assertEquals(302, signedIn.statusCode());
        assertFalse(signedIn.headers().firstValue("Location").orElseThrow().contains("error"));
        var creation = send(client, BASE + "/new", null);
        assertEquals(200, creation.statusCode(), creation.body());
        assertTrue(creation.body().contains("Create financial period"));
        var valid = Map.of("_csrf", csrf(creation), "name", "Native JSP test", "startsOn", "2130-01-01",
                "endsOn", "2130-12-31", "requestKey", input(creation, "requestKey"));
        assertEquals(403, send(client, BASE, Map.of("name", "Missing token")).statusCode());

        var invalid = new java.util.HashMap<>(valid);
        invalid.put("endsOn", "2129-12-31");
        var invalidPage = send(client, BASE, invalid);
        assertEquals(200, invalidPage.statusCode());
        assertTrue(invalidPage.body().contains("endsOn.errors"));
        assertTrue(invalidPage.body().contains("Native JSP test"));
        assertTrue(invalidPage.body().contains("Enter a closing date on or after"));

        var posted = send(client, BASE, valid);
        assertEquals(302, posted.statusCode(), posted.body());
        String destination = URI.create(posted.headers().firstValue("Location").orElseThrow()).getRawPath();
        assertEquals(BASE, destination);
        String target = BASE + "?" + URI.create(posted.headers().firstValue("Location").orElseThrow()).getRawQuery();
        assertFalse(send(client, BASE + "?created=true", null).body().contains("Financial period draft created."));
        var registered = send(client, target, null);
        assertEquals(200, registered.statusCode(), registered.body());
        assertTrue(registered.body().contains("Financial period draft created."));
        assertFalse(send(client, target, null).body().contains("Financial period draft created."));
        long id = db.queryForObject("select id from gl_periods where name='Native JSP test'", Long.class);
        assertEquals(410, send(client, "/accounting/periods/" + id, null).statusCode());
        assertEquals(404, send(client, CALCULATOR + "?periodId=" + id, null).statusCode());
        assertEquals(200, send(client, BASE + "/" + id + "/edit", null).statusCode());
        var confirm = send(client, BASE + "/" + id + "/open", null);
        assertEquals(200, confirm.statusCode(), confirm.body());
        assertEquals(302, send(client, BASE + "/" + id + "/open",
                Map.of("_csrf", csrf(confirm), "version", "0", "reason", "Enable native test dates")).statusCode());
        assertFalse(send(client, CALCULATOR + "/choices", null).body().isBlank());
        var calculator = send(client, CALCULATOR + "?periodId=" + id, null);
        assertEquals(200, calculator.statusCode(), calculator.body());
        assertTrue(Pattern.compile("<form(?=[^>]*data-depreciation-form=\"true\")(?=[^>]*data-native-navigation=\"true\")[^>]*>")
                .matcher(calculator.body()).find());
        var preview = send(client, CALCULATOR, Map.of("_csrf", csrf(calculator), "method", "STRAIGHT_LINE", "periodId", Long.toString(id),
                "cost", "12000000.00", "residualValue", "2000000.00", "availableOn", "2130-01-01", "usefulLife", "5"));
        assertEquals(200, preview.statusCode(), preview.body());
        assertTrue(preview.body().contains("10,000,000.00"));
        assertEquals("no-store", preview.headers().firstValue("Cache-Control").orElseThrow());
        var usage = send(client, CALCULATOR, Map.of("_csrf", csrf(calculator), "method", "UNITS_OF_PRODUCTION",
                "cost", "12000000.00", "residualValue", "2000000.00", "availableOn", "2130-01-01", "valuationDate", "2130-12-31", "expectedUnits", "50000"));
        assertEquals(200, usage.statusCode(), usage.body());
        assertTrue(usage.body().contains("quantities[0]"));
        var usagePreview = send(client, CALCULATOR, Map.of("_csrf", csrf(calculator), "method", "UNITS_OF_PRODUCTION",
                "cost", "12000000.00", "residualValue", "2000000.00", "availableOn", "2130-01-01", "valuationDate", "2130-12-31",
                "expectedUnits", "50000", "usageBasis", input(usage, "usageBasis"), "quantities[0]", "12000"));
        assertEquals(200, usagePreview.statusCode(), usagePreview.body());
        assertTrue(usagePreview.body().contains("9,600,000.00"));
        assertTrue(send(client, CALCULATOR + "?lang=sw", null).body().contains("Kikokotoo cha uchakavu"));

        String readerEmail = "period-reader@test.invalid";
        long reader = db.queryForObject("""
                insert into users(first_name,last_name,email,password,role_id,status_id)
                    values ('Period','Reader',?,?,(select min(role_id) from roles),1) returning id
                """, Long.class, readerEmail, passwords.encode("SyntheticPeriodReader123!"));
        for (String claim : new String[]{"workspace.accounting", "accounting.read"})
            db.update("insert into user_claims values (?,?)", reader, claim);
        db.update("insert into user_claim_denials values (?,'accounting.setup'),(?,'accounting.period.close')", reader, reader);
        var readOnly = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        var readOnlyLogin = send(readOnly, "/login", null);
        assertEquals(302, send(readOnly, "/login", Map.of("email", readerEmail, "password", "SyntheticPeriodReader123!",
                "_csrf", csrf(readOnlyLogin))).statusCode());
        var readOnlyDetail = send(readOnly, BASE + "/" + id, null);
        assertEquals(200, readOnlyDetail.statusCode());
        assertFalse(readOnlyDetail.body().contains("Close period"));
        assertEquals(403, send(readOnly, BASE + "/new", null).statusCode());
        assertEquals(403, send(readOnly, BASE + "/" + id + "/close", Map.of("_csrf", csrf(readOnlyDetail),
                "version", "1", "reason", "Forbidden" )).statusCode());
    }

    private boolean openAtOnce(long id, CountDownLatch start) throws InterruptedException {
        try {
            actAsAdmin();
            assertTrue(start.await(10, TimeUnit.SECONDS));
            periods.transition(id, 0L, false, "Concurrent activation");
            return true;
        } catch (DataAccessException e) {
            assertEquals("23P01", state(e));
            return false;
        } finally {
            clearActor();
        }
    }

    private void closeAfterInFlightSource(long id, LocalDate date) throws Exception {
        var sourceHasLock = new CountDownLatch(1);
        var finishSource = new CountDownLatch(1);
        var closerStarted = new CountDownLatch(1);
        var transaction = new TransactionTemplate(new JdbcTransactionManager(db.getDataSource()));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var source = executor.submit(() -> transaction.executeWithoutResult(status -> {
                db.queryForList("select fcms_finance_require_open_date(?)", date);
                sourceHasLock.countDown();
                try {
                    assertTrue(finishSource.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            assertTrue(sourceHasLock.await(10, TimeUnit.SECONDS));
            var closer = executor.submit(() -> {
                try {
                    actAsAdmin();
                    closerStarted.countDown();
                    periods.transition(id, 1L, true, "Close reconciled period");
                } finally {
                    clearActor();
                }
            });
            try {
                assertTrue(closerStarted.await(10, TimeUnit.SECONDS));
                assertThrows(java.util.concurrent.TimeoutException.class, () -> closer.get(500, TimeUnit.MILLISECONDS));
            } finally {
                finishSource.countDown();
            }
            source.get(10, TimeUnit.SECONDS);
            closer.get(10, TimeUnit.SECONDS);
        }
    }

    private void grantOffice() {
        for (String claim : new String[]{"workspace.accounting", "accounting.read", "accounting.setup"}) grant(claim);
    }

    private void grant(String claim) {
        db.update("insert into user_claims select id,? from users where email=? on conflict do nothing", claim, ADMIN);
    }

    private static void actAsAdmin() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(ADMIN, "", java.util.List.of()));
    }

    private static String state(DataAccessException error) { return ((SQLException) error.getMostSpecificCause()).getSQLState(); }

    private static FinancialPeriodForm form(String name, String start, String end) {
        var form = new FinancialPeriodForm();
        form.setName(name);
        form.setStartsOn(LocalDate.parse(start));
        form.setEndsOn(LocalDate.parse(end));
        form.setRequestKey(UUID.randomUUID());
        return form;
    }

    private HttpResponse<String> send(HttpClient client, String path, Map<String, String> fields) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(35));
        if (fields == null) request.GET();
        else request.header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(fields.entrySet().stream()
                        .map(field -> encode(field.getKey()) + "=" + encode(field.getValue()))
                        .collect(java.util.stream.Collectors.joining("&"))));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }

    private static String csrf(HttpResponse<String> page) { return input(page, "_csrf"); }

    private static String input(HttpResponse<String> page, String name) {
        var match = Pattern.compile("name=\"" + name + "\"[^>]+value=\"([^\"]+)\"").matcher(page.body());
        assertTrue(match.find(), () -> "Missing input " + name + " at " + page.uri());
        return match.group(1);
    }
}
