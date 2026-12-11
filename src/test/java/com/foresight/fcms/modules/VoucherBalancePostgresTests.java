package com.foresight.fcms.modules;

import static com.foresight.fcms.shared.time.ApplicationCalendar.today;
import static org.junit.jupiter.api.Assertions.*;

import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.accounting.service.*;
import com.foresight.fcms.shared.validation.FieldValidationException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"fcms.mail.initial-delay=86400000", "fcms.mail.interval=86400000",
                "fcms.backup.interval=86400000",
                "spring.autoconfigure.exclude=org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration"})
@EnabledIfEnvironmentVariable(named = "FCMS_TEST_DB_URL",
        matches = "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/fcms_codex_verify_.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class VoucherBalancePostgresTests {
    static final String SCHEMA = "voucher_balance_" + UUID.randomUUID().toString().replace("-", "");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> System.getenv("FCMS_TEST_DB_URL") + "?currentSchema=" + SCHEMA);
        p.add("spring.flyway.schemas", () -> SCHEMA);
        p.add("spring.flyway.default-schema", () -> SCHEMA);
    }

    @Autowired JdbcTemplate db;
    @Autowired VoucherService vouchers;
    @Autowired JournalService journals;
    @Autowired ActivityTransactionService configuration;
    @Autowired PostingMappingService mappings;
    @Autowired PlatformTransactionManager transactions;
    final long[] money = new long[2], other = new long[4];
    long maker, activity, secondActivity;

    @BeforeAll
    void fixtures() {
        OperationalTestClaims.enable(db);
        maker = db.queryForObject("select id from users where email='admin@fcms.local'", Long.class);
        for (int i = 2; i <= 3; i++)
            db.update("insert into users(first_name,last_name,email,password,status_id,role_id)"
                    + " select 'Balance','Fixture',?,password,1,1 from users where id=?",
                    "balance" + i + "@test.invalid", maker);
        for (int i = 0; i < 6; i++) {
            long id = db.queryForObject("insert into gl_accounts"
                    + "(code,name,classification,normal_balance,depth,parent_id,cash_account,created_by)"
                    + " select ?,?,'ASSET','DEBIT',4,id,?,? from gl_accounts where code='111000' returning id",
                    Long.class, "11100" + (i + 1), "Synthetic balance account " + i, i < 2, maker);
            if (i < 2) money[i] = id; else other[i - 2] = id;
        }
        AccountingHistoryFixtures.books(db, today().withDayOfYear(1), "ZERO",
                "admin@fcms.local", "balance2@test.invalid");
        AccountingHistoryFixtures.period(db, "Balance verification", today().withDayOfYear(1),
                today().withDayOfYear(1).plusYears(1).minusDays(1), "admin@fcms.local");
        actor(1);
        var f = new ActivityForm();
        f.setName("Synthetic balance verification");
        activity = configuration.createActivity(f);
        var second = new ActivityForm();
        second.setName("Synthetic second balance activity");
        secondActivity = configuration.createActivity(second);
    }

    void actor(int number) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                number == 1 ? "admin@fcms.local" : "balance" + number + "@test.invalid", "", List.of()));
    }

    @BeforeEach void signIn() { actor(1); }
    @AfterEach void signOut() { SecurityContextHolder.clearContext(); }

    VoucherForm.Entry entry(String side, long account, String amount) {
        var e = new VoucherForm.Entry();
        e.setSide(side); e.setAccountId(account); e.setAmount(new BigDecimal(amount));
        return e;
    }

    VoucherForm form(String kind) {
        var f = new VoucherForm();
        f.setDate(today()); f.setReference("BAL-" + UUID.randomUUID());
        f.setParty("Synthetic party"); f.setCashFlow(kind.equals("JOURNAL") ? "NONE" : "OPERATING");
        var row = f.getRows().getFirst(); row.setDescription("Synthetic transaction");
        long[] debit = kind.equals("RECEIPT") ? money : new long[]{other[0], other[1]};
        long[] credit = kind.equals("PAYMENT") ? money : new long[]{other[2], other[3]};
        row.setEntries(new ArrayList<>(List.of(entry("DEBIT", debit[0], "60.01"),
                entry("DEBIT", debit[1], "40.00"), entry("CREDIT", credit[0], "70.00"),
                entry("CREDIT", credit[1], "30.01"))));
        return f;
    }

    long approvedMapping(String kind, String cashFlow, long activityId, long debit, long credit) {
        var template = new TransactionConfigForm();
        template.setActivityId(activityId);
        template.setName("Synthetic " + kind + " " + UUID.randomUUID());
        template.setVoucherKind(kind);
        template.setCashFlow(cashFlow);
        template.setPolicyReference("Synthetic balance policy");
        var rule = new PostingMappingForm.RuleForm();
        rule.setDebitAccountId(debit);
        rule.setCreditAccountId(credit);
        template.getRules().add(rule);
        long transaction = configuration.createTransaction(template);
        var mapping = mappings.latest(transaction).orElseThrow();
        actor(2);
        configuration.reviewTemplate(transaction, mapping.id(), mapping.version(),
                configuration.transaction(transaction).version(), "approve", "Independent balance review");
        actor(1);
        return mapping.id();
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECEIPT", "PAYMENT", "JOURNAL"})
    void configuredRowsOwnTheirActivitiesAlongsideAManualRow(String kind) {
        var form = form(kind);
        var manual = form.getRows().getFirst();
        long debit = manual.getEntries().getFirst().getAccountId();
        long credit = manual.getEntries().get(2).getAccountId();
        for (long activityId : List.of(activity, secondActivity)) {
            var row = new VoucherForm.Row();
            row.setActivityId(activityId);
            row.setMappingId(approvedMapping(kind, form.getCashFlow(), activityId, debit, credit));
            row.setAmount(new BigDecimal("12.34"));
            form.getRows().add(row);
        }
        var preview = vouchers.preview(kind, form);
        assertEquals(new BigDecimal("124.69"), preview.total());
        assertEquals(Arrays.asList(null, activity, secondActivity),
                preview.rows().stream().map(VoucherService.Row::activityId).toList());
        var second = form.getRows().getLast();
        second.setActivityId(activity);
        var mismatch = assertThrows(FieldValidationException.class, () -> vouchers.preview(kind, form));
        assertEquals(List.of("rows[2].mappingId"), mismatch.fields());
        second.setActivityId(secondActivity);

        long id = vouchers.create(kind, form, true);
        assertEquals(id, vouchers.create(kind, form, true));
        assertNull(vouchers.header(id).orElseThrow().activityId());
        assertEquals(preview.rows().stream().map(VoucherService.Row::activityName).toList(),
                vouchers.rows(id).stream().map(VoucherService.Row::activityName).toList());
        actor(2);
        journals.transition(id, 1, "post", "Independent review");
        assertBalanced(id);
    }

    @ParameterizedTest
    @CsvSource({"RECEIPT,SPLIT", "PAYMENT,SPLIT", "JOURNAL,SPLIT",
            "RECEIPT,PAIR", "PAYMENT,PAIR", "JOURNAL,PAIR",
            "RECEIPT,CONFIGURED", "PAYMENT,CONFIGURED", "JOURNAL,CONFIGURED"})
    void everyEntryModeBalancesThroughCapturePostingAndReversal(String kind, String mode) {
        var f = form(kind);
        if (!mode.equals("SPLIT")) {
            var row = f.getRows().getFirst();
            long debit = row.getEntries().getFirst().getAccountId(), credit = row.getEntries().get(2).getAccountId();
            row.getEntries().clear(); row.setAmount(new BigDecimal("100.01"));
            if (mode.equals("PAIR")) {
                row.setDebitAccountId(debit); row.setCreditAccountId(credit);
                if (!kind.equals("JOURNAL")) f.setMoneyAccountId(kind.equals("RECEIPT") ? debit : credit);
            } else {
                f.setActivityId(activity);
                row.setMappingId(approvedMapping(kind, f.getCashFlow(), activity, debit, credit));
            }
        }
        var preview = vouchers.preview(kind, f);
        assertEquals(0, new BigDecimal("100.01").compareTo(preview.total()));
        for (var row : preview.rows()) {
            BigDecimal debit = BigDecimal.ZERO, credit = BigDecimal.ZERO;
            for (var e : row.postings())
                if (e.side().equals("DEBIT")) debit = debit.add(e.amount()); else credit = credit.add(e.amount());
            assertEquals(0, debit.compareTo(credit));
            assertEquals(0, row.amount().compareTo(debit));
        }
        for (boolean submit : List.of(false, true)) {
            actor(1); f.setRequestKey(UUID.randomUUID()); f.setReference("BAL-" + UUID.randomUUID());
            long id = vouchers.create(kind, f, submit);
            assertEquals(id, vouchers.create(kind, f, submit));
            assertEquals(submit ? "SUBMITTED" : "DRAFT", journals.find(id).state());
            assertBalanced(id);
            if (!submit) journals.transition(id, 0, "submit", "");
            actor(2); journals.transition(id, 1, "post", "Independent balance review");
            assertEquals("POSTED", journals.find(id).state()); assertBalanced(id);
            actor(3);
            long reversal = journals.reverse(id, UUID.randomUUID(), today(), "Synthetic balance reversal");
            journals.transition(reversal, 0, "submit", "");
            actor(2); journals.transition(reversal, 1, "post", "Independent reversal review");
            assertEquals("POSTED", journals.find(reversal).state()); assertBalanced(reversal);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECEIPT", "PAYMENT", "JOURNAL"})
    void eachTransactionMustBalanceEvenWhenTheVoucherTotalsBalance(String kind) {
        for (String action : List.of("preview", "draft", "submit")) {
            var f = form(kind);
            f.getRows().add(form(kind).getRows().getFirst());
            f.getRows().get(0).getEntries().get(3).setAmount(new BigDecimal("30.00"));
            f.getRows().get(1).getEntries().get(3).setAmount(new BigDecimal("30.02"));
            var error = assertThrows(FieldValidationException.class, () -> {
                if (action.equals("preview")) vouchers.preview(kind, f);
                else vouchers.create(kind, f, action.equals("submit"));
            });
            assertEquals("accounting.error.balance", error.getMessage());
            assertEquals(List.of("rows[0].entries"), error.fields());
            assertNotCaptured(f);
        }
    }

    @ParameterizedTest
    @CsvSource({"RECEIPT,30.00", "PAYMENT,30.00", "JOURNAL,30.00",
            "RECEIPT,30.02", "PAYMENT,30.02", "JOURNAL,30.02"})
    void oneCentImbalanceCannotBePreviewedSavedOrSubmitted(String kind, String credit) {
        for (String action : List.of("preview", "draft", "submit")) {
            var f = form(kind);
            f.getRows().getFirst().getEntries().get(3).setAmount(new BigDecimal(credit));
            var error = assertThrows(FieldValidationException.class, () -> {
                if (action.equals("preview")) vouchers.preview(kind, f);
                else vouchers.create(kind, f, action.equals("submit"));
            });
            assertEquals("accounting.error.balance", error.getMessage());
            assertEquals(List.of("rows[0].entries"), error.fields());
            assertNotCaptured(f);
        }
    }

    @ParameterizedTest
    @CsvSource({"RECEIPT,DEBIT", "PAYMENT,DEBIT", "JOURNAL,DEBIT",
            "RECEIPT,CREDIT", "PAYMENT,CREDIT", "JOURNAL,CREDIT"})
    void neitherSideCanBeOmittedFromAnyTransaction(String kind, String missingSide) {
        for (String action : List.of("preview", "draft", "submit")) {
            var f = form(kind);
            f.getRows().add(form(kind).getRows().getFirst());
            f.getRows().get(1).getEntries().removeIf(e -> e.getSide().equals(missingSide));
            var error = assertThrows(FieldValidationException.class, () -> {
                if (action.equals("preview")) vouchers.preview(kind, f);
                else vouchers.create(kind, f, action.equals("submit"));
            });
            assertEquals("accounting.error.balance", error.getMessage());
            assertEquals(List.of("rows[1].entries"), error.fields());
            assertNotCaptured(f);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECEIPT", "PAYMENT", "JOURNAL"})
    void databaseRejectsOffsettingUnbalancedTransactionsAtCommit(String kind) {
        var control = form(kind);
        control.getRows().add(form(kind).getRows().getFirst());
        new TransactionTemplate(transactions).executeWithoutResult(status -> captureUnchecked(kind, control));
        long controlId = db.queryForObject("select id from gl_journals where maker_id=? and request_key=?",
                Long.class, maker, control.getRequestKey());
        assertBalanced(controlId);
        var f = form(kind);
        f.getRows().add(form(kind).getRows().getFirst());
        f.getRows().get(0).getEntries().get(3).setAmount(new BigDecimal("30.00"));
        f.getRows().get(1).getEntries().get(3).setAmount(new BigDecimal("30.02"));
        // Bypass voucher validation, but keep the globally balanced ledger and all envelope evidence matching.
        var error = assertThrows(RuntimeException.class, () -> new TransactionTemplate(transactions)
                .executeWithoutResult(status -> captureUnchecked(kind, f)));
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        assertInstanceOf(SQLException.class, cause);
        assertEquals("23514", ((SQLException) cause).getSQLState());
        assertTrue(cause.getMessage().contains("Voucher envelope must match its complete balanced journal"));
        assertNotCaptured(f);
    }

    void captureUnchecked(String kind, VoucherForm f) {
        var journal = new JournalForm();
        journal.setKind(kind); journal.setDate(f.getDate()); journal.setReference(f.getReference());
        journal.setDescription("Synthetic bypass"); journal.setEvidenceReference("Synthetic evidence");
        journal.setCashFlow(f.getCashFlow()); journal.setRequestKey(f.getRequestKey());
        var lines = new ArrayList<JournalLineForm>();
        for (var row : f.getRows()) for (var e : row.getEntries()) {
            var line = new JournalLineForm(); line.setAccountId(e.getAccountId());
            if (e.getSide().equals("DEBIT")) line.setDebit(e.getAmount()); else line.setCredit(e.getAmount());
            lines.add(line);
        }
        journal.setLines(lines);
        long id = journals.createDraft(journal);
        String number = vouchers.reserve(kind, f.getRequestKey(), f.getDate()).number();
        db.update("update gl_voucher_number_reservations set journal_id=? where actor_id=? and request_key=?",
                id, maker, f.getRequestKey());
        db.update("insert into gl_vouchers(journal_id,number,party,money_account_id,payload_hash,row_count,total,reference)"
                + " values (?,?,?,? ,?,2,200.02,?)", id, number, f.getParty(),
                kind.equals("JOURNAL") ? null : money[0], "0".repeat(64), f.getReference());
        int ordinal = 0, line = 0;
        for (var row : f.getRows()) {
            db.update("insert into gl_voucher_rows(journal_id,ordinal,component,description,amount)"
                    + " values (?,?,'TOTAL',?,100.01)", id, ++ordinal, row.getDescription());
            int entry = 0;
            for (var e : row.getEntries())
                db.update("insert into gl_voucher_entries(journal_id,ordinal,entry_no,line_number,side,account_id,amount)"
                        + " values (?,?,?,?,?,?,?)", id, ordinal, ++entry, ++line, e.getSide(), e.getAccountId(), e.getAmount());
        }
        if (!kind.equals("JOURNAL")) for (long account : money)
            db.update("insert into gl_voucher_money_references(journal_id,account_id,reference) values (?,?,?)",
                    id, account, f.getReference());
    }

    void assertNotCaptured(VoucherForm f) {
        assertEquals(0L, db.queryForObject("select count(*) from gl_journals where maker_id=? and request_key=?",
                Long.class, maker, f.getRequestKey()));
        assertEquals(0L, db.queryForObject("select count(*) from gl_voucher_number_reservations where actor_id=? and request_key=?",
                Long.class, maker, f.getRequestKey()));
    }

    void assertBalanced(long id) {
        var journal = journals.find(id);
        BigDecimal debit = journal.lines().stream().map(AccountingViews.Line::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credit = journal.lines().stream().map(AccountingViews.Line::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertTrue(debit.signum() > 0); assertEquals(0, debit.compareTo(credit));
        assertEquals(0L, db.queryForObject("select count(*) from (select ordinal from gl_voucher_postings"
                + " where journal_id=? group by ordinal having sum(case when side='DEBIT' then amount else -amount end)<>0) invalid",
                Long.class, id));
    }
}
