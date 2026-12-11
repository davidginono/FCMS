package com.foresight.fcms.accounting.service;

import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.dto.RegisterPage;
import com.foresight.fcms.shared.dto.RegisterQuery;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Public accounting cashbook query used by the Finance workspace; no subsidiary balances. */
@Service
public class PettyCashService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final AccountingService accounting;
    private final String accountCode;

    public PettyCashService(JdbcTemplate db, AccessService access, AccountingService accounting,
            @Value("${fcms.petty-cash.account-code:}") String accountCode) {
        this.db = db;
        this.access = access;
        this.accounting = accounting;
        this.accountCode = accountCode.trim();
    }

    public record Account(long id, String code, String name, boolean active) {}
    public record Movement(long id, long journalId, LocalDate date, String number, String reference,
            String party, String accounts, String description, String kind, BigDecimal debit,
            BigDecimal credit, BigDecimal balance, boolean expense, String href) {
        public BigDecimal paid() { return credit.subtract(debit); }
    }
    public record Balances(BigDecimal opening, BigDecimal closing, BigDecimal current) {}
    public record Workspace(Account account, boolean booksReady, LocalDate today,
            Balances balances, RegisterPage<Movement> records, long historyPending) {}

    @Transactional(readOnly = true)
    public Optional<Account> account() {
        access.require("accounting.read");
        // Names never identify a group or multiple accounts. Production can pin the immutable code.
        var matches = db.query("select id,code,name,active from gl_accounts where depth=4"
                + " and cash_account and normal_balance='DEBIT' and "
                + (accountCode.isEmpty() ? "lower(name)='petty cash'" : "code=?")
                + " order by id limit 2",
                (r, n) -> new Account(r.getLong(1), r.getString(2), r.getString(3), r.getBoolean(4)),
                accountCode.isEmpty() ? new Object[0] : new Object[]{accountCode});
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    @Transactional(readOnly = true)
    public Account expenseAccount() {
        access.require("finance.read");
        var account = account().filter(Account::active)
                .orElseThrow(() -> new IllegalArgumentException("petty.accountUnavailable"));
        return account;
    }

    private static final String MOVEMENTS = """
        with movements as (
         select l.id,j.id journal_id,j.effective_date,j.kind,j.reference,
          coalesce(v.number,j.reference) number,coalesce(v.party,ov.party,'') party,
          coalesce(nullif(l.description,''),j.description) description,l.debit,l.credit,
          sum(l.debit-l.credit) over(order by j.effective_date,
           case when j.kind='OPENING' then 0 else 1 end,j.id,l.line_number) balance,
          coalesce(original.id,j.id) source_journal,l.line_number,
          case when v.journal_id is not null then '/accounting/vouchers/' ||
           case j.kind when 'PAYMENT' then 'payments' when 'RECEIPT' then 'receipts' else 'journals' end
           || '/' || j.id else '/accounting/journals/' || j.id end href
         from gl_lines l join gl_journals j on j.id=l.journal_id
         left join gl_vouchers v on v.journal_id=j.id
         left join gl_journals original on original.id=j.reverses_id
         left join gl_vouchers ov on ov.journal_id=original.id
         where l.account_id=? and j.state='POSTED' and j.effective_date<=?
        ), classified as (
         select m.*,counter.accounts,
          (counter.expense and case when m.kind='REVERSAL' then m.debit>0 else m.credit>0 end) expense
         from movements m
         left join gl_voucher_postings cash on cash.journal_id=m.source_journal
          and cash.line_number=m.line_number
         left join lateral (
          select string_agg(distinct d.account_name,', ' order by d.account_name) accounts,
           bool_and(a.classification='EXPENSE') expense
          from gl_lines d join gl_accounts a on a.id=d.account_id
          where d.journal_id=m.source_journal
           and (case when m.kind='REVERSAL' then
            case when m.debit>0 then d.debit>0 else d.credit>0 end
            else case when m.credit>0 then d.debit>0 else d.credit>0 end end)
           and (cash.ordinal is null or exists(select 1 from gl_voucher_postings p
            where p.journal_id=d.journal_id and p.line_number=d.line_number and p.ordinal=cash.ordinal))
         ) counter on true
         where m.kind<>'OPENING'
        )
        select * from classified where effective_date between ? and ?
         and (?='MOVEMENTS' or expense)
         and lower(reference||' '||number||' '||party||' '||description||' '||coalesce(accounts,'')) like ? escape '!'
        """;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Workspace workspace(RegisterQuery query) {
        access.require("finance.read");
        var today = com.foresight.fcms.shared.time.ApplicationCalendar.today();
        var account = account().orElse(null);
        var books = accounting.books();
        LocalDate opening = books.map(b -> b.openingDate()).orElse(today.withDayOfYear(1));
        if (query.getFrom() == null) query.setFrom(opening.isAfter(today.withDayOfYear(1)) ? opening : today.withDayOfYear(1));
        if (query.getTo() == null) query.setTo(today);
        if (query.getStatus().isEmpty()) query.setStatus("EXPENSES");
        if (!Set.of("EXPENSES", "MOVEMENTS").contains(query.getStatus()))
            throw new IllegalArgumentException("error.invalid");
        query.validate();
        if (query.getFrom().isBefore(opening) || query.getTo().isAfter(today))
            throw new IllegalArgumentException("error.dates");
        boolean ready = books.map(b -> b.ready()).orElse(false);
        if (account == null || !ready)
            return new Workspace(account, ready, today, null, RegisterPage.of(List.of(), query), 0);
        var balances = db.queryForObject("""
            select coalesce(sum(l.debit-l.credit) filter(where j.effective_date<?
             or (j.kind='OPENING' and j.effective_date<=?)),0),
             coalesce(sum(l.debit-l.credit) filter(where j.effective_date<=?),0),
             coalesce(sum(l.debit-l.credit),0)
            from gl_lines l join gl_journals j on j.id=l.journal_id
            where l.account_id=? and j.state='POSTED' and j.effective_date<=?
            """, (r, n) -> new Balances(r.getBigDecimal(1), r.getBigDecimal(2), r.getBigDecimal(3)),
                query.getFrom(), query.getFrom(), query.getTo(), account.id(), today);
        var order = query.order(Map.ofEntries(Map.entry("date", "effective_date"),
                Map.entry("number", "number"), Map.entry("reference", "reference"),
                Map.entry("party", "party"), Map.entry("accounts", "accounts"),
                Map.entry("description", "description"), Map.entry("kind", "kind"),
                Map.entry("debit", "debit"), Map.entry("credit", "credit"),
                Map.entry("paid", "credit-debit"), Map.entry("balance", "balance")));
        var rows = db.query(MOVEMENTS + " order by " + order + " limit ? offset ?", (r, n) ->
                new Movement(r.getLong("id"), r.getLong("journal_id"),
                    r.getObject("effective_date", LocalDate.class), r.getString("number"),
                    r.getString("reference"), r.getString("party"), r.getString("accounts"),
                    r.getString("description"), r.getString("kind"), r.getBigDecimal("debit"),
                    r.getBigDecimal("credit"), r.getBigDecimal("balance"), r.getBoolean("expense"),
                    r.getString("href")), account.id(), today, query.getFrom(), query.getTo(),
                query.getStatus(), query.pattern(), query.getSize()+1, query.offset());
        long pending = db.queryForObject("select count(*) from gl_source_coverage where source_kind='LEDGER_PETTY'"
                + " and (source_date is null or source_date<=?) and coverage not in ('POSTED','OPENING_COVERED')",
                Long.class, today);
        return new Workspace(account, ready, today, balances, RegisterPage.of(rows, query), pending);
    }

    /** Called inside the posting transaction, after the journal is locked, for every voucher kind. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void checkPosting(long journal) {
        var designated = account();
        if (designated.isEmpty()) {
            boolean touchesCandidate = Boolean.TRUE.equals(db.queryForObject(
                    "select exists(select 1 from gl_lines l join gl_accounts a on a.id=l.account_id"
                    + " where l.journal_id=? and "
                    + (accountCode.isEmpty() ? "lower(a.name)='petty cash')" : "a.code=?)"),
                    Boolean.class, accountCode.isEmpty() ? new Object[]{journal} : new Object[]{journal,accountCode}));
            if (touchesCandidate) throw new IllegalArgumentException("petty.accountUnavailable");
            return;
        }
        long account = designated.get().id();
        if (!Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from gl_lines where journal_id=? and account_id=?)",
                Boolean.class, journal, account))) return;
        db.queryForList("select id from gl_accounts where id=? for update", account);
        // A separate statement after the row lock sees earlier committed postings at READ COMMITTED.
        var balance = db.queryForObject("select coalesce(sum(l.debit-l.credit),0) from gl_lines l"
                + " join gl_journals j on j.id=l.journal_id where l.account_id=?"
                + " and (j.state='POSTED' or j.id=?)", BigDecimal.class, account, journal);
        if (balance.signum()<0) throw new IllegalArgumentException("error.insufficient");
    }
}
