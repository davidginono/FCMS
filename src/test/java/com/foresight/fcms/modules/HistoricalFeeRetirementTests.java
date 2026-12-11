package com.foresight.fcms.modules;

import static org.junit.jupiter.api.Assertions.*;

import com.foresight.fcms.finance.ledger.model.LedgerKind;
import com.foresight.fcms.finance.ledger.service.LedgerService;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;

import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "fcms.mail.initial-delay=3600000",
            "fcms.mail.interval=3600000",
            "fcms.backup.interval=3600000"
        })
@EnabledIfEnvironmentVariable(
        named = "FCMS_TEST_DB_URL",
        matches = "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HistoricalFeeRetirementTests {
    static final String SCHEMA =
            "fee_retirement_" + UUID.randomUUID().toString().replace("-", "");
    static final String PASSWORD = "DashboardVerification123!";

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

    @org.springframework.beans.factory.annotation.Value("${local.server.port}")
    int port;


    void actor(String email) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(email, "", List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    BigDecimal n(String value) {
        return new BigDecimal(value);
    }

    long post(LedgerKind kind, int year, String direction, String amount, long units) {
        boolean in = direction.equals("IN");
        String category = kind == LedgerKind.BULK
                ? in ? "STOCK_PURCHASE" : "CLIENT_SALE"
                : "Synthetic";
        String signedAmount = (kind == LedgerKind.BULK ? !in : in) ? amount : "-" + amount;
        var movement = new AccountingHistoryFixtures.LedgerMovement(signedAmount, "Synthetic dashboard " + kind, category);
        movement.date = LocalDate.of(year, 11, 1);
        movement.reference = "Dashboard";
        movement.units = in ? units : -units;
        return AccountingHistoryFixtures.ledgerEntry(db, kind, movement,
                SecurityContextHolder.getContext().getAuthentication().getName());
    }

    @BeforeAll
    void fixtures() throws Exception {
        OperationalTestClaims.enable(db);
        actor("admin@fcms.local");
        post(LedgerKind.BULK, 2026, "IN", "200.25", 100);
        post(LedgerKind.BULK, 2026, "OUT", "50.02", 10);
        post(LedgerKind.PETTY, 2025, "IN", "1000.00", 0);
        post(LedgerKind.PETTY, 2026, "OUT", "300.01", 0);
    }

    @Test
    void datedBulkHistoryAndPettyBalanceRetainTheirSigns() {
        actor("admin@fcms.local");
        assertEquals(n("-150.23"),ledger.yearTotal(LedgerKind.BULK,2026));
        assertEquals(n("699.99"),ledger.balance(LedgerKind.PETTY).amount());
    }

    @Test
    void retiredFeeRegisterAndExportsHaveNoRoutes() throws Exception {
        var web = browser("admin@fcms.local");
        var overview = get(web,"/overview");
        assertEquals(200,overview.statusCode());
        assertTrue(overview.body().contains("No open financial period"));
        assertFalse(overview.body().contains("id=\"queue-mine\""));
        for (String category : List.of("saccos", "amcos", "unions", "microfinance", "others")) {
            String base = "/clients/" + category + "/fees";
            for (String suffix : List.of("", "/annual", "/annual/print.pdf", "/annual/export.csv"))
                assertEquals(404, get(web, base + suffix).statusCode(), base + suffix);
        }
        assertEquals(200, get(web, "/clients/saccos").statusCode());
        assertFalse(get(web, "/clients/saccos").body().contains("/clients/saccos/fees"));
    }

    String value(String html, String name) {
        var m = Pattern.compile("name=\"" + name + "\"[^>]*value=\"([^\"]*)\"").matcher(html);
        assertTrue(m.find());
        return m.group(1);
    }

    HttpClient browser(String email) throws Exception {
        var web =
                HttpClient.newBuilder()
                        .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                        .build();
        var page = get(web, "/login");
        String body =
                "email="
                        + URLEncoder.encode(email, StandardCharsets.UTF_8)
                        + "&password="
                        + URLEncoder.encode(
                                email.equals("admin@fcms.local") ? "ChangeMe123!" : PASSWORD,
                                StandardCharsets.UTF_8)
                        + "&_csrf="
                        + URLEncoder.encode(value(page.body(), "_csrf"), StandardCharsets.UTF_8);
        var response =
                web.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/login"))
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(HttpRequest.BodyPublishers.ofString(body))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(302, response.statusCode());
        return web;
    }

    HttpResponse<String> get(HttpClient web, String path) throws Exception {
        return web.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .timeout(Duration.ofSeconds(45))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

}
