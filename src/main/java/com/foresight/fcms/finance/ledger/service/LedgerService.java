package com.foresight.fcms.finance.ledger.service;

import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.finance.ledger.dto.*;
import com.foresight.fcms.finance.ledger.model.LedgerKind;
import com.foresight.fcms.shared.dto.*;
import com.foresight.fcms.shared.time.ApplicationCalendar;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.*;
import java.util.*;

@Service
public class LedgerService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;

    public LedgerService(JdbcTemplate db, AccessService access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    private static final String FILTER =
            " where e.kind=? and lower(e.description||' '||e.reference||' '||e.category) like ?"
                + " escape '!' and (?::date is null or e.transaction_date>=?::date) and (?::date is"
                + " null or e.transaction_date<=?::date) and (?='' or e.category=?)";

    private String selection(LedgerKind kind) {
        // Apply search/date/category filters after the chronological balance, so earlier movements
        // remain included.
        boolean chronological = kind == LedgerKind.PETTY;
        String source =
                chronological
                        ? "(select l.*,sum(amount_delta) over(order by transaction_date,id rows"
                              + " unbounded preceding) running_balance from ledger_entries l where"
                              + " kind='"
                              + kind.name()
                              + "')"
                        : kind == LedgerKind.BULK ? "fcms_bulk_sms_register" : "ledger_entries";
        return "select e.*,"
                + (chronological ? "e.running_balance" : "e.balance_after")
                + " as display_balance,u.first_name||' '||u.last_name as actor,"
                + (kind == LedgerKind.BULK
                        ? "coalesce(nullif(e.voucher_client,''),c.saccos_name,'') as client,"
                          + "case when e.sms_journal_id is null and e.sms_adjustment_id is null then"
                        : "coalesce(c.saccos_name,'') as client,")
                + "(select r.id from ledger_entries r where r.reversal_of=e.id)"
                + (kind == LedgerKind.BULK ? " end" : "") + " as reversed_by"
                + (kind == LedgerKind.BULK ? "" : ",null::bigint sms_journal_id,null::bigint sms_adjustment_id,'' link_kind")
                + " from " + source
                + " e join iam_staff_directory u on u.id=e.actor_id left join client_saccos_directory c on c.id=e.client_id";
    }

    private List<Object> parameters(LedgerKind kind, RegisterQuery q) {
        q.validate();
        var from = q.getFrom();
        var to = q.getTo();
        String category = "";
        if (q instanceof LedgerQuery filter) {
            category = kind == LedgerKind.BULK ? filter.getCategory() : "";
            if (!filter.getYear().isEmpty()) {
                var first = java.time.LocalDate.of(Integer.parseInt(filter.getYear()), 1, 1);
                var last = first.plusYears(1).minusDays(1);
                from = from == null || from.isBefore(first) ? first : from;
                to = to == null || to.isAfter(last) ? last : to;
            }
        }
        return new ArrayList<>(
                Arrays.asList(kind.name(), q.pattern(), from, from, to, to, category, category));
    }

    private LedgerView row(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new LedgerView(
                r.getLong("id"),
                r.getString("kind"),
                r.getObject("transaction_date", java.time.LocalDate.class),
                r.getString("description"),
                r.getString("category"),
                r.getString("reference"),
                r.getString("payment_mode"),
                r.getBigDecimal("amount_delta"),
                r.getLong("units_delta"),
                r.getBigDecimal("display_balance"),
                r.getLong("units_after"),
                r.getLong("actor_id"),
                r.getString("actor"),
                r.getObject("reversal_of", Long.class),
                r.getObject("reversed_by", Long.class),
                r.getString("client"),r.getObject("sms_journal_id",Long.class),
                r.getObject("sms_adjustment_id",Long.class),r.getString("link_kind"));
    }

    @Transactional(readOnly = true)
    public RegisterPage<LedgerView> list(LedgerKind k, RegisterQuery q) {
        access.require("finance.read");
        var args = parameters(k, q);
        args.add(q.getSize() + 1);
        args.add(q.offset());
        String order =
                q.order(
                        Map.ofEntries(
                                Map.entry("id", "e.id"),
                                Map.entry("date", "e.transaction_date"),
                                Map.entry("description", "e.description"),
                                Map.entry("category", "e.category"),
                                Map.entry("reference", "e.reference"),
                                Map.entry("amount", "e.amount_delta"),
                                Map.entry("amountIn", "greatest(e.amount_delta,0)"),
                                Map.entry("amountOut", "greatest(-e.amount_delta,0)"),
                                Map.entry("units", "e.units_delta"),
                                Map.entry("unitsIn", "greatest(e.units_delta,0)"),
                                Map.entry("unitsOut", "greatest(-e.units_delta,0)"),
                                Map.entry("unitsBefore", "e.units_after-e.units_delta"),
                                Map.entry("unitsAfter", "e.units_after"),
                                Map.entry("balance", "display_balance"),
                                Map.entry("actor", "actor")));
        return RegisterPage.of(
                db.query(
                        selection(k) + FILTER + " order by " + order
                                + (k == LedgerKind.BULK ? ",e.link_kind,e.movement_ordinal" : "") + " limit ? offset ?",
                        this::row,
                        args.toArray()),
                q);
    }

    public record Totals(BigDecimal amountIn, BigDecimal amountOut, long unitsIn, long unitsOut) {
        public BigDecimal profit() {
            return amountIn.subtract(amountOut);
        }
    }

    public record Workspace(
            RegisterPage<LedgerView> records,
            Balance balance,
            Totals totals,
            List<Integer> years) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Workspace workspace(LedgerKind kind, LedgerQuery q) {
        access.require("finance.read");
        var totals =
                db.queryForObject(
                        "select"
                            + " coalesce(sum(greatest(amount_delta,0)),0),coalesce(sum(greatest(-amount_delta,0)),0),coalesce(sum(greatest(units_delta,0)),0),coalesce(sum(greatest(-units_delta,0)),0)"
                            + (kind == LedgerKind.BULK ? " from fcms_bulk_sms_register e" : " from ledger_entries e")
                                + FILTER,
                        (r, n) ->
                                new Totals(
                                        r.getBigDecimal(1),
                                        r.getBigDecimal(2),
                                        r.getLong(3),
                                        r.getLong(4)),
                        parameters(kind, q).toArray());
        var years =
                db.queryForList(
                        "select y from (select distinct extract(year from transaction_date)::int y"
                            + (kind == LedgerKind.BULK ? " from fcms_bulk_sms_register" : " from ledger_entries")
                            + " where kind=? union select ?::int) years order"
                            + " by y desc limit 102",
                        Integer.class,
                        kind.name(),
                        com.foresight.fcms.shared.time.ApplicationCalendar.today().getYear());
        return new Workspace(list(kind, q), balance(kind), totals, years);
    }

    @Transactional(readOnly = true)
    public LedgerView find(LedgerKind k, long id) {
        access.require("finance.read");
        return db
                .query(selection(k) + " where e.kind=? and e.id=?" + (k == LedgerKind.BULK ? " and sms_journal_id is null and sms_adjustment_id is null" : ""), this::row, k.name(), id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("error.missing"));
    }

    @Transactional(readOnly = true)
    public Balance balance(LedgerKind k) {
        access.require("finance.read");
        return db.queryForObject(
                "select balance,units from ledger_accounts where kind=?",
                (r, n) -> new Balance(r.getBigDecimal(1), r.getLong(2)),
                k.name());
    }

    /** Actual signed movements in the selected calendar year, including linked reversals. */
    @Transactional(readOnly = true)
    public BigDecimal yearTotal(LedgerKind kind, int year) {
        access.require("finance.read");
        if (year < 2000 || year > 2100) throw new IllegalArgumentException("error.invalid");
        var from = java.time.LocalDate.of(year, 1, 1);
        return db.queryForObject(
                "select coalesce(sum(amount_delta),0) from ledger_entries"
                        + " where kind=? and transaction_date>=? and transaction_date<?",
                BigDecimal.class,
                kind.name(),
                from,
                from.plusYears(1));
    }

    @Transactional
    public long reverse(LedgerKind k, long id, UUID request, String reason) {
        var a = access.require("finance.reverse");
        if (reason == null || reason.isBlank() || reason.length() > 500)
            throw new IllegalArgumentException("error.invalid");
        var current =
                db.queryForObject(
                        "select balance,units from ledger_accounts where kind=? for update",
                        (r, n) -> new Balance(r.getBigDecimal(1), r.getLong(2)),
                        k.name());
        var original = find(k, id);
        if (original.actorId() == a.id() || original.reversalOf() != null)
            throw new IllegalArgumentException("error.invalid");
        if (original.reversedBy() != null) return original.reversedBy();
        var delta = original.amount().negate();
        var units = -original.units();
        var next = current.amount().add(delta);
        long nextUnits = Math.addExact(current.units(), units);
        checkBalance(k, next, nextUnits);
        long reversal = db.queryForObject(
                """
                insert into ledger_entries(kind,transaction_date,description,category,reference,payment_mode,
                    amount_delta,units_delta,actor_id,request_key,payload_hash,reversal_of,balance_after,units_after)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
                """,
                Long.class, k.name(), ApplicationCalendar.today(), reason, original.category(), "REV-" + id,
                original.paymentMode(), delta, units, a.id(), request, "reversal-" + id, id, next, nextUnits);
        db.update(
                "update ledger_accounts set balance=?,units=?,version=version+1 where kind=?",
                next,
                nextUnits,
                k.name());
        audit.record(a.id(), "finance.reverse", "ledger_entries", id, "Reversal " + reversal);
        return reversal;
    }

    public static void checkBalance(LedgerKind k, BigDecimal balance, long units) {
        if ((k == LedgerKind.PETTY && balance.signum() < 0) || units < 0)
            throw new IllegalArgumentException("error.insufficient");
    }

    public record Balance(BigDecimal amount, long units) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public java.util.List<LedgerView> report(LedgerKind kind, RegisterQuery query) {
        access.require("finance.read");
        int original = query.getPage();
        int size = query.getSize();
        try {
            query.setSize(100);
            var rows = new java.util.ArrayList<LedgerView>();
            for (int p = 0; p <= 10; p++) {
                query.setPage(p);
                var page = list(kind, query);
                rows.addAll(page.rows());
                if (rows.size() > 1000) throw new IllegalArgumentException("error.narrowReport");
                if (!page.hasNext()) return java.util.List.copyOf(rows);
            }
            throw new IllegalArgumentException("error.narrowReport");
        } finally {
            query.setPage(original);
            query.setSize(size);
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LedgerReport reportSnapshot(LedgerKind kind, RegisterQuery query) {
        var rows = report(kind, query);
        var current = balance(kind);
        BigDecimal in = BigDecimal.ZERO, out = BigDecimal.ZERO;
        long unitsIn = 0, unitsOut = 0;
        for (var row : rows) {
            if (row.amount().signum() > 0) in = in.add(row.amount());
            else out = out.subtract(row.amount());
            if (row.units() > 0) unitsIn = Math.addExact(unitsIn, row.units());
            else unitsOut = Math.subtractExact(unitsOut, row.units());
        }
        return new LedgerReport(
                rows,
                in,
                out,
                unitsIn,
                unitsOut,
                current.amount(),
                current.units(),
                java.time.Instant.now());
    }
}
