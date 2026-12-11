package com.foresight.fcms.modules;

import com.foresight.fcms.accounting.service.FinancialPeriodService;
import com.foresight.fcms.overview.OverviewService;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import com.foresight.fcms.workforce.model.WorkKind;
import com.foresight.fcms.workforce.service.WorkService;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "FCMS_TEST_DB_URL", matches = "jdbc:postgresql://127[.]0[.]0[.]1:5432/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OverviewPostgresTests {
    private static final String SCHEMA = "overview_" + UUID.randomUUID().toString().replace("-", "");
    private static final String PASSWORD = "SyntheticOverview123!";
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> System.getenv("FCMS_TEST_DB_URL") + "?currentSchema=" + SCHEMA);
        p.add("spring.flyway.schemas", () -> SCHEMA);
        p.add("spring.flyway.default-schema", () -> SCHEMA);
    }

    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder encoder;
    @Autowired OverviewService service;
    @Autowired FinancialPeriodService periods;
    @Autowired WorkService work;
    @Value("${local.server.port}") int port;
    final LocalDate today = ApplicationCalendar.today();
    final LocalDate start = today.withDayOfYear(1).minusDays(5), end = today.plusMonths(1);
    long owner, checker, period, active, leave, journal, sms;

    private long user(String name, String... grants) {
        long id = db.queryForObject("""
                insert into users(first_name,last_name,email,password,status_id,role_id)
                values ('Overview',?,?,?,1,98) returning id
                """, Long.class, name, name + "@test.invalid", encoder.encode(PASSWORD));
        for (String grant : grants) db.update("insert into user_claims(user_id,claim) values (?,?)", id, grant);
        return id;
    }
    private void actor(String name) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(name + "@test.invalid", "", List.of()));
    }
    private long item(String kind, long user, String name, String state, LocalDate from, LocalDate to) {
        return db.queryForObject("""
                insert into work_items(kind,owner_id,subject,description,status,start_at,end_at,created_by,prepared_by,request_key)
                values (?,?,?,'Test work item',?,?,?,?,?,?) returning id
                """, Long.class, kind, user, name, state, from.atStartOfDay(), to.atTime(12,0), user, user, UUID.randomUUID());
    }
    private long journal(String name, String state, LocalDate date) {
        return db.queryForObject("""
                insert into gl_journals(kind,reference,description,evidence_reference,effective_date,period_id,cash_flow,state,maker_id,request_key,payload_hash)
                values ('JOURNAL',?,'Test record','TEST',?,?,'NONE',?,?,?,repeat('a',64)) returning id
                """, Long.class, name, date, period, state, owner, UUID.randomUUID());
    }

    @BeforeAll void setup() {
        db.update("insert into roles(role_id,role_name) values (98,'Overview synthetic')");
        owner = user("owner","workspace.accounting","dashboard.read","accounting.read","accounting.write",
                "task.read","task.write","leave.read","leave.write","staff-report.read","staff-report.write");
        checker = user("checker","workspace.accounting","dashboard.read","accounting.read","accounting.review",
                "leave.read","leave.read.all","leave.review","staff-report.read","staff-report.read.all","staff-report.review");
        user("staff","dashboard.read","task.read","task.write");
        user("director","workspace.director","dashboard.read","accounting.read","accounting.review");
        user("admin","workspace.admin","iam.user.read","dashboard.read");
        user("denied","workspace.admin","iam.user.read");
        period = db.queryForObject("insert into gl_periods(name,starts_on,ends_on,created_by) values ('Current test period',?,?,?) returning id",
                Long.class, start,end,owner);
        db.update("insert into gl_periods(name,starts_on,ends_on,state,created_by) values ('Draft overlap',?,?,'DRAFT',?)",start,end,owner);
        active = item("TASK",owner,"Work across opening","PLANNED",start.minusDays(2),start);
        item("TASK",owner,"Earlier only","PLANNED",start.minusDays(3),start.minusDays(1));
        item("TASK",owner,"Later only","PLANNED",end.plusDays(1),end.plusDays(2));
        item("TASK",owner,"Finished","COMPLETED",today,today);
        item("TASK",checker,"Someone else's task","PLANNED",today,today);
        leave = item("LEAVE",owner,"Submitted leave","SUBMITTED",today,today);
        long group = item("REPORT",owner,"Reviewer's group","SUBMITTED",today,today);
        db.update("insert into work_participants(work_id,user_id) values (?,?)",group,checker);
        journal = journal("Journal for checking","SUBMITTED",today);
        journal("Future journal","SUBMITTED",today.plusDays(1));
        journal("My financial draft","DRAFT",today);
        sms = db.queryForObject("""
                insert into gl_sms_stock_adjustments(effective_date,reference,reason,units_delta,maker_id,request_key)
                values (?,'SMS for checking','Test adjustment',3,?,?) returning id
                """,Long.class,today,owner,UUID.randomUUID());
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test @Transactional void periodAndEligibilityFollowRealWorkflows() {
        actor("owner");
        assertEquals("Current test period", periods.openOn(start).orElseThrow().name());
        assertTrue(periods.openOn(end).isPresent());
        assertTrue(periods.openOn(start.minusDays(1)).isEmpty());
        var mine = service.read("","").mine().rows();
        assertEquals(List.of("Work across opening","My financial draft"), mine.stream().map(r -> r.subject()).toList());
        assertEquals("/tasks/" + active,mine.getFirst().href());
        assertTrue(service.read("","").reviews().rows().isEmpty());
        work.transition(WorkKind.TASK,active,0,"complete","");
        assertTrue(service.read("","").mine().rows().stream().noneMatch(r -> r.id()==active && r.family()==0));
        actor("checker");
        var review = service.read("","").reviews().rows();
        assertEquals(List.of("/leaves/" + leave,"/accounting/journals/" + journal,"/accounting/vouchers/sms-adjustments/" + sms),
                review.stream().map(r -> r.href()).toList());
        work.transition(WorkKind.LEAVE,leave,0,"approve","Checked dates");
        assertEquals(2,service.read("","").reviews().rows().size());
        actor("director");
        assertEquals(List.of("/accounting/journals/" + journal),service.read("","").reviews().rows().stream().map(r -> r.href()).toList());
        actor("staff");
        assertTrue(service.read("","").mine().rows().isEmpty());
        actor("denied");
        assertThrows(AccessDeniedException.class,() -> service.read("",""));
        assertEquals("/admin/users",service.home());
    }

    @Test @Transactional void pagingKeepsEveryEligibleItemAndSupportsBackNavigation() {
        actor("owner");
        for (int i=0;i<18;i++) item("TASK",owner,"Page item " + i,"PLANNED",today,today);
        var page = service.read("","").mine();
        assertEquals(8,page.rows().size());
        var second = service.read(page.next(),"").mine();
        assertEquals(page.rows(),service.read(second.previous(),"").mine().rows());
        var last = service.read(second.next(),"").mine();
        assertNull(last.next());
        var unique = new HashSet<String>();
        for (var current : List.of(page,second,last)) current.rows().forEach(r -> assertTrue(unique.add(r.href())));
        assertEquals(20,unique.size());
        assertThrows(IllegalArgumentException.class,() -> service.read("bad",""));
    }

    private HttpResponse<String> get(HttpClient web, String path) throws Exception {
        return web.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
    private HttpClient login(String name) throws Exception {
        var web = HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        var token = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(get(web,"/login").body());
        assertTrue(token.find());
        var body = "email="+name+"%40test.invalid&password="+PASSWORD+"&_csrf="+URLEncoder.encode(token.group(1),StandardCharsets.UTF_8);
        var response = web.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/login"))
                .header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(302,response.statusCode());
        assertEquals(name.equals("denied") ? "/admin/users" : "/overview",URI.create(response.headers().firstValue("location").orElseThrow()).getPath());
        return web;
    }

    @Test void localizedShortcutPagesAndBookmarksRespectWorkspaceAccess() throws Exception {
        var reviewer = login("checker");
        var bookmark = get(reviewer,"/accounting/dashboard?financialYearId=999");
        assertEquals(302,bookmark.statusCode());
        assertTrue(bookmark.headers().firstValue("location").orElseThrow().endsWith("/overview"));
        for (var lang : List.of("en","sw")) {
            var page = get(reviewer,"/overview?financialYearId=999&lang="+lang);
            assertEquals(200,page.statusCode());
            assertTrue(page.body().contains(lang.equals("sw") ? "Zinazosubiri uhakiki wangu" : "Awaiting my review"));
            assertFalse(page.body().contains("name=\"financialYearId\""));
            assertTrue(page.body().contains("SMS for checking"));
            assertFalse(page.body().contains("Reviewer's group"));
        }
        for (var path : List.of("/leaves/"+leave,"/accounting/journals/"+journal,"/accounting/vouchers/sms-adjustments/"+sms))
            assertEquals(200,get(reviewer,path).statusCode(),path);
        var staff = login("staff");
        assertEquals(403,get(staff,"/accounting/dashboard").statusCode());
        assertEquals(200,get(staff,"/overview").statusCode());
        assertEquals(200,get(login("admin"),"/overview").statusCode());
        assertEquals(403,get(login("denied"),"/overview").statusCode());
    }
}
