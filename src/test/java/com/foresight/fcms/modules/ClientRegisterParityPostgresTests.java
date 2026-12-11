package com.foresight.fcms.modules;

import static org.junit.jupiter.api.Assertions.*;

import com.foresight.fcms.client.category.dto.*;
import com.foresight.fcms.client.category.model.ClientCategory;
import com.foresight.fcms.client.category.service.ClientCategoryService;
import com.foresight.fcms.client.service.ClientProfileService;
import com.foresight.fcms.client.dto.ClientRegisterQuery;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.client.saccos.service.SaccosService;
import com.foresight.fcms.client.service.ClientContractService;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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
import java.util.*;
import java.util.regex.Pattern;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "fcms.mail.initial-delay=86400000",
            "fcms.mail.interval=86400000",
            "fcms.backup.interval=86400000",
            "spring.autoconfigure.exclude=org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"
        })
@EnabledIfEnvironmentVariable(
        named = "FCMS_TEST_DB_URL",
        matches = "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/fcms_codex_verify_[a-zA-Z0-9_]+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientRegisterParityPostgresTests {
    static final String SCHEMA = "clients_" + UUID.randomUUID().toString().replace("-", "");
    static final String CLERK = "client-clerk@test.invalid", STAFF = "client-staff@test.invalid";
    static final String CONTRACTS = ".verification/" + SCHEMA + "/contracts";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry p) {
        p.add(
                "spring.datasource.url",
                () -> System.getenv("FCMS_TEST_DB_URL") + "?currentSchema=" + SCHEMA);
        p.add("spring.flyway.schemas", () -> SCHEMA);
        p.add("spring.flyway.default-schema", () -> SCHEMA);
        p.add("fcms.storage.contract-dir", () -> CONTRACTS);
    }

    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder passwords;
    @Autowired ClientCategoryService categories;
    @Autowired SaccosService saccos;
    @Autowired ClientContractService contracts;
    @Autowired ClientProfileService profiles;

    @org.springframework.beans.factory.annotation.Value("${local.server.port}")
    int port;

    @BeforeAll
    void setup() {
        for (var role : Map.of(CLERK, "Accounts Clerk", STAFF, "Staff").entrySet())
            db.update(
                    "insert into users(first_name,last_name,email,password,status_id,role_id)"
                            + " values('Client','Test',?,?,1,(select role_id from roles where"
                            + " role_name=?))",
                    role.getKey(),
                    passwords.encode("Verification123!"),
                    role.getValue());
    }

    void actor(String email) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(email, "", List.of()));
    }

    @BeforeEach
    void actor() {
        actor(CLERK);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    ClientCategoryForm form(ClientCategory category, String name) {
        var f = categories.newForm(category);
        f.setClientName(name);
        f.setRegion("Test");
        return f;
    }

    @Test
    void categoryFieldsArePersistedWithoutInventedAssignments() {
        for (var category : ClientCategory.values()) {
            var f = form(category, "Fields " + category);
            f.setWithholdingTax(new BigDecimal("22.11"));
            f.setCommission(new BigDecimal("33.22"));
            f.setProgrammerCost(new BigDecimal("44.33"));
            f.setBulkSmsFee(new BigDecimal("55.44"));
            f.setHostingFee(new BigDecimal("66.55"));
            f.setOperationalStatus("INACTIVE");
            f.setAnnualFee(new BigDecimal("999999999999.99"));
            long id = categories.createClient(category, f, null);
            var r = categories.findClient(category, id);
            assertEquals(0, r.annualFee().compareTo(f.getAnnualFee()));
            assertEquals(
                    category.isWithholdingTaxSupported() ? f.getWithholdingTax() : BigDecimal.ZERO,
                    r.withholdingTax().stripTrailingZeros());
            assertEquals(
                    category.isCommissionSupported() ? f.getCommission() : BigDecimal.ZERO,
                    r.commission().stripTrailingZeros());
            assertEquals(
                    category.isBulkSmsSupported() ? f.getBulkSmsFee() : BigDecimal.ZERO,
                    r.bulkSmsFee().stripTrailingZeros());
            assertEquals(
                    category.isHostingSupported() ? f.getHostingFee() : BigDecimal.ZERO,
                    r.hostingFee().stripTrailingZeros());
            if (category == ClientCategory.MICROFINANCE)
                assertEquals(0, r.programmerCost().signum());
            else assertEquals(0, r.programmerCost().compareTo(f.getProgrammerCost()));
            assertEquals(
                    category.isOperationalStatusSupported() ? "INACTIVE" : null,
                    r.operationalStatus());
            assertEquals(category.isFinancialYearSupported(), r.financialYearId() != null);
            var edit = categories.formFor(category, id);
            long year = 1L;
            edit.setFinancialYearId(category == ClientCategory.OTHERS ? year : r.financialYearId());
            edit.setOperationalStatus("ACTIVE");
            edit.setProgrammerCost(new BigDecimal("7.89"));
            categories.updateClient(category, id, edit, null);
            var updated = categories.findClient(category, id);
            assertEquals(
                    r.financialYearId(),
                    updated.financialYearId());
            assertEquals(0, updated.programmerCost().compareTo(new BigDecimal("7.89")));
            assertTrue(db.queryForObject("select exists(select 1 from audit_events where action='client.amount.update' and resource=? and resource_id=? and detail like '%field=programmerCost; before=%; after=7.89')",Boolean.class,category.getTableName(),id));
            assertThrows(
                    OptimisticLockingFailureException.class,
                    () -> categories.updateClient(category, id, edit, null));
            if (category.isOperationalStatusSupported())
                assertTrue(
                        db.queryForObject(
                                "select exists(select 1 from audit_events where resource=? and"
                                        + " resource_id=? and action='client.status.update' and"
                                        + " detail='before=INACTIVE; after=ACTIVE')",
                                Boolean.class,
                                category.getTableName(),
                                id));
        }
    }

    @Test
    void directSaccosAmountCorrectionsAreAuditedWithoutPostingAndStaleRetriesLeaveNoAudit() {
        var f=saccos.newForm();f.setSaccosName("Audited correction");f.setRegion("Synthetic");f.setAnnualFee(new BigDecimal("1000.01"));f.setAmount(new BigDecimal("475.13"));
        long id=saccos.createSaccos(f,null);int journals=db.queryForObject("select count(*) from gl_journals",Integer.class);
        var edit=saccos.formFor(id);edit.setAmount(new BigDecimal("450.12"));edit.setWithholdingTax(new BigDecimal("25.01"));edit.setDatePaid(java.time.LocalDate.of(2026,11,1));saccos.updateSaccos(id,edit,null);
        assertEquals(new BigDecimal("450.12"),saccos.findSaccos(id).amount());assertEquals(new BigDecimal("25.01"),saccos.findSaccos(id).withholdingTax());
        assertEquals(journals,db.queryForObject("select count(*) from gl_journals",Integer.class));
        assertEquals(2,db.queryForObject("select count(*) from audit_events where resource='saccos' and resource_id=? and action='client.amount.update'",Integer.class,id));
        assertTrue(db.queryForObject("select exists(select 1 from audit_events where resource='saccos' and resource_id=? and detail like '%field=amount; before=475.13; after=450.12')",Boolean.class,id));
        assertThrows(OptimisticLockingFailureException.class,()->saccos.updateSaccos(id,edit,null));
        assertEquals(2,db.queryForObject("select count(*) from audit_events where resource='saccos' and resource_id=? and action='client.amount.update'",Integer.class,id));
    }

    @Test
    void othersIgnoreYearFiltersAndKeepHistoricValuesOutOfInputs() {
        long id =
                categories.createClient(
                        ClientCategory.OTHERS,
                        form(ClientCategory.OTHERS, "Other all dates"),
                        null);
        db.update("update other_clients set financial_year_id=1 where id=?", id);
        var f = new ClientCategoryFilter();
        f.setFinancialYearId(999999L);
        f.setSearch("Other all dates");
        var list = categories.findClients(ClientCategory.OTHERS, f, PageRequest.of(0, 10));
        assertEquals(1, list.page().getTotalElements());
        assertNull(f.getFinancialYearId());
        var profileQuery = new ClientRegisterQuery();
        profileQuery.setSearch("Other all dates");
        assertEquals(1,profiles.list("others",profileQuery,999999L,null).rows().size());
        var edit = categories.formFor(ClientCategory.OTHERS, id);
        edit.setFinancialYearId(999999L);
        categories.updateClient(ClientCategory.OTHERS, id, edit, null);
        assertEquals(
                1,
                db.queryForObject(
                        "select financial_year_id from other_clients where id=?", Long.class, id));
        var missing = form(ClientCategory.AMCOS, "Missing year");
        missing.setFinancialYearId(null);
        assertThrows(
                IllegalArgumentException.class,
                () -> categories.createClient(ClientCategory.AMCOS, missing, null));
    }

    @Test
    void editStatusIsIndependentOfPaymentAndMoney() {
        for(var category:ClientCategory.values()) {
            var f=form(category,"Status "+category);f.setAnnualFee(new BigDecimal("100.01"));f.setAmount(new BigDecimal("30.02"));
            long id=categories.createClient(category,f,null);var edit=categories.formFor(category,id);edit.setOperationalStatus("INACTIVE");
            categories.updateClient(category,id,edit,null);var row=categories.findClient(category,id);
            assertEquals("INACTIVE",row.operationalStatus());assertEquals(f.getPaymentStatusId(),row.paymentStatusId());assertEquals(new BigDecimal("30.02"),row.amount());
            var stale=edit;assertThrows(OptimisticLockingFailureException.class,()->categories.updateClient(category,id,stale,null));
            edit=categories.formFor(category,id);edit.setOperationalStatus("INVALID");var invalid=edit;
            assertThrows(IllegalArgumentException.class,()->categories.updateClient(category,id,invalid,null));
        }
    }

    @Test
    void eachDeclaredColumnHasABoundedServerSort() {
        var filter = new ClientRegisterQuery();
        filter.setSize(10);
        for (String category : List.of("saccos","amcos","unions","microfinance","others")) {
            for (String column : List.of("name","entryDate","region","contract","memberCount","contacts","number")) {
                filter.setSort(column);
                for (String direction : List.of("asc","desc")) {
                    filter.setDirection(direction);
                    assertTrue(profiles.list(category,filter,null,null).rows().size() <= 10);
                }
            }
        }
    }

    @Test
    void competingStatusEditsCannotBothCommit() throws Exception {
        long id=categories.createClient(ClientCategory.AMCOS,form(ClientCategory.AMCOS,"Concurrent status"),null);
        var f=categories.formFor(ClientCategory.AMCOS,id);f.setOperationalStatus("INACTIVE");
        var g=categories.formFor(ClientCategory.AMCOS,id);g.setClientName("Concurrent rename");
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start=new java.util.concurrent.CountDownLatch(1);var results=new ArrayList<java.util.concurrent.Future<Boolean>>();
            for(var edit:List.of(f,g))results.add(pool.submit(()->{actor(CLERK);start.await();try{categories.updateClient(ClientCategory.AMCOS,id,edit,null);return true;}catch(OptimisticLockingFailureException expected){return false;}finally{clear();}}));
            start.countDown();int successes=0;for(var result:results)if(result.get(30,java.util.concurrent.TimeUnit.SECONDS))successes++;assertEquals(1,successes);
        }
    }

    MockMultipartFile pdf() throws Exception {
        var out = new java.io.ByteArrayOutputStream();
        var doc = new com.lowagie.text.Document();
        com.lowagie.text.pdf.PdfWriter.getInstance(doc, out);
        doc.open();
        doc.add(new com.lowagie.text.Paragraph("Synthetic contract"));
        doc.close();
        return new MockMultipartFile(
                "contractUpload", "contract.pdf", "application/pdf", out.toByteArray());
    }

    @Test
    void contractUpdatesAreIndependentVersionedAndRetainOldFiles() throws Exception {
        for (var category : ClientCategory.values()) {
            var f = form(category, "Contract " + category);
            f.setAnnualFee(new BigDecimal("123.45"));
            long id = categories.createClient(category, f, null);
            contracts.updateContract(category.getSlug(), id, 0, pdf());
            var r = categories.findClient(category, id);
            String old = r.contractFile();
            assertEquals(0, r.annualFee().compareTo(f.getAnnualFee()));
            assertTrue(categories.contract(category, id).exists());
            contracts.updateContract(category.getSlug(), id, 1, pdf());
            assertTrue(java.nio.file.Files.exists(java.nio.file.Path.of(CONTRACTS, old)));
            assertThrows(
                    OptimisticLockingFailureException.class,
                    () -> contracts.updateContract(category.getSlug(), id, 1, pdf()));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            contracts.updateContract(
                                    category.getSlug(),
                                    id,
                                    2,
                                    new MockMultipartFile(
                                            "contractUpload",
                                            "bad.pdf",
                                            "application/pdf",
                                            "invalid".getBytes())));
            assertEquals(2, contracts.find(category.getSlug(), id).version());
        }
    }

    @Test
    void nativeMultipartContractCommandsValidateFilesAndReturnFeedback() throws Exception {
        var web = session(CLERK);
        for (String slug : List.of("saccos", "amcos", "unions", "microfinance", "others")) {
            long id;
            if (slug.equals("saccos")) {
                var f = saccos.newForm();
                f.setSaccosName("Native contract");
                f.setRegion("Test");
                id = saccos.createSaccos(f, null);
            } else {
                var category = ClientCategory.fromSlug(slug);
                id =
                        categories.createClient(
                                category, form(category, "Native contract " + slug), null);
            }
            String path = "/clients/" + slug + "/" + id + "/contract";
            var edit = get(web, path + "/edit");
            assertEquals(200, edit.statusCode());
            var bad = contractPost(web, path, csrf(edit.body()), "invalid".getBytes());
            assertEquals(200, bad.statusCode());
            assertTrue(bad.body().contains("id=\"contractUpload-errors\""));
            var saved = contractPost(web, path, csrf(bad.body()), pdf().getBytes());
            assertEquals(302, saved.statusCode());
            var detail = get(web, saved.headers().firstValue("location").orElseThrow());
            assertEquals(200, detail.statusCode());
            assertTrue(detail.body().contains("Contract updated successfully."));
            assertEquals(200, get(web, path).statusCode());
            var stale =
                    contractPost(
                            web, path, csrf(get(web, path + "/edit").body()), pdf().getBytes());
            assertEquals(200, stale.statusCode());
            assertTrue(stale.body().contains("fcms-alert"));
            assertEquals(1, contracts.find(slug, id).version());
        }
    }

    HttpResponse<String> contractPost(HttpClient web, String path, String csrf, byte[] bytes)
            throws Exception {
        String boundary = "client-test-" + UUID.randomUUID();
        var body = new java.io.ByteArrayOutputStream();
        for (var field : Map.of("_csrf", csrf, "version", "0").entrySet())
            body.write(
                    ("--"
                                    + boundary
                                    + "\r\nContent-Disposition: form-data; name=\""
                                    + field.getKey()
                                    + "\"\r\n\r\n"
                                    + field.getValue()
                                    + "\r\n")
                            .getBytes(StandardCharsets.UTF_8));
        body.write(
                ("--"
                                + boundary
                                + "\r\n"
                                + "Content-Disposition: form-data; name=\"contractUpload\";"
                                + " filename=\"contract.pdf\"\r\n"
                                + "Content-Type: application/pdf\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
        body.write(bytes);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return web.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> get(HttpClient web, String path) throws Exception {
        return web.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port).resolve(path))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    String csrf(String html) {
        var m = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(html);
        assertTrue(m.find());
        return m.group(1);
    }

    HttpResponse<String> post(HttpClient web, String path, Map<String, String> fields)
            throws Exception {
        String data =
                fields.entrySet().stream()
                        .map(
                                e ->
                                        URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
                                                + "="
                                                + URLEncoder.encode(
                                                        e.getValue(), StandardCharsets.UTF_8))
                        .collect(java.util.stream.Collectors.joining("&"));
        return web.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(data))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    HttpClient session(String email) throws Exception {
        var web =
                HttpClient.newBuilder()
                        .cookieHandler(new CookieManager())
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        var login = get(web, "/login");
        assertEquals(
                302,
                post(
                                web,
                                "/login",
                                Map.of(
                                        "email",
                                        email,
                                        "password",
                                        "Verification123!",
                                        "_csrf",
                                        csrf(login.body())))
                        .statusCode());
        return web;
    }

    @Test
    void profileRegistersExposeDownloadsAndNativePrint() throws Exception {
        var web = session(CLERK);
        for (String slug : List.of("saccos", "amcos", "unions", "microfinance", "others")) {
            String route = "/clients/" + slug;
            var register = get(web, route + "?lang=en");
            assertEquals(200, register.statusCode(), slug);
            assertTrue(register.body().contains("Add New Client"), slug);
            assertTrue(register.body().contains("data-client-print href="), slug);
            assertEquals("DENY", register.headers().firstValue("x-frame-options").orElseThrow());
            var workbook = get(web, route + "/export.xlsx?financialYearId=2");
            assertEquals(200, workbook.statusCode());
            assertTrue(workbook.headers().firstValue("content-type").orElseThrow()
                    .contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            assertEquals(410, get(web, route + "/export.csv?financialYearId=2").statusCode());
            var pdf = get(web, route + "/print.pdf?financialYearId=2");
            assertEquals(200, pdf.statusCode(), slug);
            assertEquals("DENY", pdf.headers().firstValue("x-frame-options").orElseThrow());
            assertTrue(pdf.headers().firstValue("content-disposition").orElseThrow().startsWith("attachment;"));
            assertTrue(workbook.headers().firstValue("content-disposition").orElseThrow().startsWith("attachment;"));
            var print = get(web, route + "/print?financialYearId=2");
            assertTrue(print.body().contains("data-client-print-ready"), slug);
            assertEquals("SAMEORIGIN", print.headers().firstValue("x-frame-options").orElseThrow());
            assertEquals(200, print.statusCode(), slug);
        }
    }

    @Test
    void largeFilteredRegisterDefaultsToAllMatchingRowsAcrossAllFormats() throws Exception {
        db.update("insert into saccos(saccos_name, region, financial_year_id, client_status_id)"
                + " select ? || i, 'Synthetic', 1, 1 from generate_series(1,2340) i", "FixtureBulkExport ");
        try {
            var web = session(CLERK);
            String path = "/clients/saccos";
            String filters = "?search=FixtureBulkExport&sort=number&direction=asc&page=3";
            var workbook = download(web, path + "/export.xlsx" + filters);
            assertEquals(200, workbook.statusCode());
            try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                    new java.io.ByteArrayInputStream(workbook.body()))) {
                var rows = book.getSheetAt(0);
                assertEquals(2340, rows.getLastRowNum());
                assertEquals("FixtureBulkExport 1", rows.getRow(1).getCell(0).getStringCellValue());
                assertEquals("FixtureBulkExport 2340", rows.getRow(2340).getCell(0).getStringCellValue());
            }
            var pdf = download(web, path + "/print.pdf" + filters);
            assertEquals(200, pdf.statusCode());
            try (var document = new com.lowagie.text.pdf.PdfReader(pdf.body())) {
                assertTrue(document.getNumberOfPages() > 1);
                assertTrue(new com.lowagie.text.pdf.parser.PdfTextExtractor(document)
                        .getTextFromPage(document.getNumberOfPages()).contains("FixtureBulkExport 2340"));
            }
            var print = get(web, path + "/print" + filters);
            assertEquals(200, print.statusCode());
            assertTrue(print.body().contains("FixtureBulkExport 2340"));
            assertTrue(print.body().contains("data-client-print-ready"));
        } finally {
            db.update("delete from saccos where saccos_name like ?", "FixtureBulkExport %");
        }
    }

    @Test
    void duplicateProfilesRenderOnceAndRegionFiltersRetainHistoricalRows() throws Exception {
        String name = "FixtureRepeatProfile";
        String insert = "insert into saccos(saccos_name, region, entry_date, financial_year_id, client_status_id, amount)"
                + " values (?, ?, ?::date, ?, 1, ?) returning id";
        long older = db.queryForObject(insert, Long.class, name, "Arusha", "2021-01-15", 1, 10);
        long newer = db.queryForObject(insert, Long.class, name, "ARUSHA", "2021-01-15", 2, 25);
        long otherDate = db.queryForObject(insert, Long.class, name, "Arusha", "2022-01-15", 1, 3);
        db.queryForObject(insert, Long.class, name, "Mwanza", "2021-01-15", 2, 4);
        db.update("update saccos set canonical_client_id=? where id=?", newer, older);
        try {
            var web = session(CLERK);
            String route = "/clients/saccos";
            var list = get(web, route + "?search=" + name + "&region=arusha");
            assertEquals(200, list.statusCode());
            assertTrue(list.body().contains("name=\"region\" value=\"arusha\""));
            assertTrue(list.body().contains(route + "/" + newer + "\""));
            assertTrue(list.body().contains(route + "/" + otherDate + "\""));
            assertFalse(list.body().contains(route + "/" + older + "\""));
            assertFalse(list.body().contains("Mwanza"));
            assertTrue(list.body().contains("/export.xlsx?region=arusha"));
            var workbook = download(web, route + "/export.xlsx?search=" + name + "&region=ARUSHA");
            assertEquals(200, workbook.statusCode());
            try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                    new java.io.ByteArrayInputStream(workbook.body()))) {
                assertEquals(2, book.getSheetAt(0).getLastRowNum());
            }
            var historical = get(web, route + "?search=" + name + "&region=arusha&financialYearId=1");
            assertEquals(200, historical.statusCode());
            assertTrue(historical.body().contains(route + "/" + older + "\""));
            assertEquals(10, db.queryForObject("select amount from saccos where id=?", Integer.class, older));
        } finally {
            db.update("delete from saccos where saccos_name=?", name);
        }
    }

    private HttpResponse<byte[]> download(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port).resolve(path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void nativeCreateEditRegistersAndRetiredActionsRenderForAllFiveCategories() throws Exception {
        var web = session(CLERK);
        for (String slug : List.of("saccos", "amcos", "unions", "microfinance", "others")) {
            String route = "/clients/" + slug;
            var create = get(web, route + "/new");
            assertEquals(200, create.statusCode(), slug);
            String html = create.body();
            boolean other = slug.equals("others");
            assertTrue(html.contains("id=\"name\"") && html.contains("id=\"contractUpload\""));
            for(String field:List.of("financialYearId","operationalStatus","withholdingTax","programmerCost","datePaid","essFee"))
                assertFalse(html.contains("id=\""+field+"\""),field);
            var fields = new LinkedHashMap<String, String>();
            fields.put("_csrf", csrf(html));
            fields.put("name", "HTTP " + slug);
            fields.put("region", "Test");
            fields.put("entryDate", "2026-11-01");
            fields.put("memberCount", "-1");
            var invalid = post(web, route, fields);
            assertEquals(200, invalid.statusCode());
            assertTrue(invalid.body().contains("id=\"memberCount.errors\""), slug);
            assertTrue(invalid.body().contains("HTTP " + slug));
            fields.put("memberCount", "25");
            fields.put("_csrf", csrf(invalid.body()));
            var saved = post(web, route, fields);
            assertEquals(302, saved.statusCode(), saved.body());
            String destination = saved.headers().firstValue("location").orElseThrow();
            assertTrue(destination.contains(route + "?"));
            assertTrue(destination.contains("_notice="));
            long yearId=db.queryForObject("select id from financial_year where fyear='2026'",Long.class);
            if (!other) assertTrue(destination.contains("financialYearId="+yearId));
            var list = get(web, destination);
            assertEquals(200, list.statusCode());
            assertTrue(list.body().contains("Client created successfully."), slug);
            String table =
                    slug.equals("saccos") ? "saccos" : ClientCategory.fromSlug(slug).getTableName();
            long id =
                    db.queryForObject(
                            "select id from "
                                    + table
                                    + " where "
                                    + (slug.equals("saccos") ? "saccos_name" : "client_name")
                                    + "=?",
                            Long.class,
                            "HTTP " + slug);
            assertEquals(200, get(web, route + "/" + id).statusCode());
            var edit = get(web, route + "/" + id + "/edit");
            assertEquals(200, edit.statusCode());
            assertFalse(edit.body().contains("id=\"financialYearId\""));
            assertFalse(edit.body().contains("id=\"contractUpload\""));
            assertEquals(200, get(web, route + "/" + id + "/contract/edit").statusCode());
            assertEquals(404,get(web,route+"/"+id+"/lifecycle").statusCode());
            assertEquals(404,get(web,route+"/"+id+"/finance").statusCode());
            assertFalse(edit.body().contains("Client finances"));assertFalse(edit.body().contains("readonly=\"readonly\""));
            assertTrue(edit.body().contains("id=\"operationalStatus\""));
            var sorted = get(web, route + "?financialYearId="+yearId+"&sort=memberCount&direction=desc");
            assertEquals(200, sorted.statusCode());
            assertTrue(sorted.body().contains("data-table-sort-key=\"memberCount\""));
            assertTrue(sorted.body().contains(route + "/" + id + "/contract/edit"));
            assertTrue(list.body().contains("HTTP " + slug));
            var sw = get(web, route + "/new?lang=sw");
            assertEquals(200, sw.statusCode());
            assertTrue(sw.body().contains("Idadi ya wanachama"));
            assertEquals(200, get(web, route + "?lang=en").statusCode());
            assertEquals(200, get(web, route + "/print.pdf?financialYearId=2").statusCode());
            assertEquals(403, post(web, route, Map.of("clientName", "No CSRF")).statusCode());
        }
        assertEquals(403, get(session(STAFF), "/clients/amcos").statusCode());
    }
}
