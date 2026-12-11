package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.FinancialPeriodForm;
import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.finance.service.FinancePeriodGuardService;
import com.foresight.fcms.shared.dto.RegisterPage;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinancialPeriodService {
    private static final String COLUMNS = "id,name,starts_on,ends_on,state,version,closed_at,close_reason";
    private static final Map<String, String> SORT = Map.of(
            "id", "id", "name", "lower(name)", "start", "starts_on", "end", "ends_on", "status", "state");

    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;
    private final FinancePeriodGuardService finance;

    public FinancialPeriodService(JdbcTemplate db, AccessService access, AuditService audit,
            FinancePeriodGuardService finance) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.finance = finance;
    }

    @Transactional(readOnly = true)
    public RegisterPage<Period> register(RegisterQuery query) {
        actor("accounting.read");
        if (!Set.of("", "DRAFT", "OPEN", "CLOSED").contains(query.getStatus()))
            throw new IllegalArgumentException("error.invalid");
        return RegisterPage.of(db.query("select " + COLUMNS + " from gl_periods"
                        + " where lower(name) like ? escape '!' and (?='' or state=?) order by "
                        + query.order(SORT) + " limit ? offset ?", FinancialPeriodService::row,
                query.pattern(), query.getStatus(), query.getStatus(), query.getSize() + 1, query.offset()), query);
    }

    @Transactional(readOnly = true)
    public Period find(long id) {
        actor("accounting.read");
        return load(id, false);
    }

    @Transactional(readOnly = true)
    public Period draftForEdit(long id) {
        actor("accounting.setup");
        var period = load(id, false);
        requireState(period, "DRAFT");
        return period;
    }

    @Transactional(readOnly = true)
    public RegisterPage<Choice> choices(String search, int page) {
        actor("accounting.read");
        var query = new RegisterQuery();
        query.setSearch(search);
        query.setPage(page);
        return RegisterPage.of(db.query("""
                select id,name,ends_on from gl_periods where state in ('OPEN','CLOSED')
                    and lower(name) like ? escape '!' order by ends_on desc,id desc limit ? offset ?
                """, FinancialPeriodService::choice, query.pattern(), query.getSize() + 1, query.offset()), query);
    }

    @Transactional(readOnly = true)
    public Optional<Choice> valuationPeriod(long id) {
        actor("accounting.read");
        return db.query("select id,name,ends_on from gl_periods where id=? and state in ('OPEN','CLOSED')",
                FinancialPeriodService::choice, id).stream().findFirst();
    }

    @Transactional
    public Creation create(FinancialPeriodForm form) {
        var actor = actor("accounting.setup");
        validateDates(form);
        if (form.getRequestKey() == null) throw new IllegalArgumentException("error.invalid");
        String name = form.getName().strip();
        String hash = fingerprint(form);
        var inserted = db.query("""
                insert into gl_periods(name,starts_on,ends_on,state,created_by,create_key,create_hash)
                values (?,?,?,'DRAFT',?,?,?) on conflict(created_by,create_key) do nothing returning id
                """, (r, n) -> r.getLong(1), name, form.getStartsOn(), form.getEndsOn(), actor.id(),
                form.getRequestKey(), hash);
        if (inserted.isEmpty()) {
            return db.queryForObject("select id,create_hash from gl_periods where created_by=? and create_key=?",
                    (r, n) -> {
                        if (!hash.equals(r.getString("create_hash"))) throw new IllegalArgumentException("error.conflict");
                        return new Creation(r.getLong("id"), false);
                    }, actor.id(), form.getRequestKey());
        }
        long id = inserted.getFirst();
        audit.record(actor.id(), "accounting.period.create", "gl_periods", id,
                "DRAFT " + describe(name, form.getStartsOn(), form.getEndsOn()));
        return new Creation(id, true);
    }

    @Transactional
    public boolean edit(long id, FinancialPeriodForm form) {
        var actor = actor("accounting.setup");
        validateDates(form);
        var old = load(id, true);
        requireVersion(old, form.getVersion());
        requireState(old, "DRAFT");
        String name = form.getName().strip();
        if (old.name().equals(name) && old.startsOn().equals(form.getStartsOn()) && old.endsOn().equals(form.getEndsOn()))
            return false;
        db.update("update gl_periods set name=?,starts_on=?,ends_on=?,version=version+1 where id=?",
                name, form.getStartsOn(), form.getEndsOn(), id);
        audit.record(actor.id(), "accounting.period.edit", "gl_periods", id,
                describe(old.name(), old.startsOn(), old.endsOn()) + " -> " + describe(name, form.getStartsOn(), form.getEndsOn()));
        return true;
    }

    @Transactional
    public void transition(long id, Long version, boolean closing, String reason) {
        var actor = actor(closing ? "accounting.period.close" : "accounting.setup");
        if (reason == null || reason.isBlank() || reason.length() > 500)
            throw new FieldValidationException("period.error.reason", "reason");
        var period = load(id, true);
        requireVersion(period, version);
        requireState(period, closing ? "OPEN" : "DRAFT");
        if (closing && !period.endsOn().isBefore(ApplicationCalendar.today()))
            throw new IllegalArgumentException("period.error.tooEarly");

        String explanation = reason.strip();
        finance.synchronize(id, period.startsOn(), period.endsOn(), closing, explanation);
        if (closing) {
            db.update("""
                    update gl_periods set state='CLOSED',closed_by=?,closed_at=current_timestamp,
                        close_reason=?,version=version+1 where id=?
                    """, actor.id(), explanation, id);
        } else {
            db.update("update gl_periods set state='OPEN',version=version+1 where id=?", id);
        }
        audit.record(actor.id(), closing ? "accounting.period.close" : "accounting.period.open", "gl_periods", id,
                (closing ? "OPEN -> CLOSED " : "DRAFT -> OPEN ") + describe(period.name(), period.startsOn(), period.endsOn())
                        + " | " + explanation);
    }

    public record CurrentPeriod(String name, LocalDate startsOn, LocalDate endsOn) {}

    /** Overview may display the period dates without granting access to accounting configuration. */
    @Transactional(readOnly = true)
    public Optional<CurrentPeriod> openOn(LocalDate date) {
        access.require("dashboard.read");
        return db.query("select name,starts_on,ends_on from gl_periods where state='OPEN' and ? between starts_on and ends_on",
                (r, n) -> new CurrentPeriod(r.getString(1), r.getObject(2, LocalDate.class),
                        r.getObject(3, LocalDate.class)), date).stream().findFirst();
    }

    private AccessService.Actor actor(String claim) {
        var actor = access.require("workspace.accounting");
        actor.require("accounting.read");
        actor.require(claim);
        return actor;
    }

    private Period load(long id, boolean lock) {
        return db.query("select " + COLUMNS + " from gl_periods where id=?" + (lock ? " for update" : ""),
                FinancialPeriodService::row, id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static Period row(ResultSet r, int row) throws SQLException {
        return new Period(r.getLong("id"), r.getString("name"), r.getObject("starts_on", LocalDate.class),
                r.getObject("ends_on", LocalDate.class), r.getString("state"), r.getLong("version"),
                r.getObject("closed_at", OffsetDateTime.class), r.getString("close_reason"));
    }

    private static Choice choice(ResultSet r, int row) throws SQLException {
        return new Choice(r.getLong("id"), r.getString("name"), r.getObject("ends_on", LocalDate.class));
    }

    private static void requireState(Period period, String state) {
        if (!period.state().equals(state)) throw new OptimisticLockingFailureException("Financial period state changed");
    }

    private static void requireVersion(Period period, Long version) {
        if (version == null || period.version() != version)
            throw new OptimisticLockingFailureException("Financial period version changed");
    }

    private static void validateDates(FinancialPeriodForm form) {
        if (form.getName() == null || form.getName().isBlank() || form.getName().length() > 100)
            throw new FieldValidationException("error.invalid", "name");
        if (form.getStartsOn() == null || form.getStartsOn().getYear() < 1 || form.getStartsOn().getYear() > 9999)
            throw new FieldValidationException("error.dates", "startsOn");
        if (form.getEndsOn() == null || form.getEndsOn().isBefore(form.getStartsOn()) || form.getEndsOn().getYear() > 9999)
            throw new FieldValidationException("period.error.dateOrder", "endsOn");
    }

    private static String fingerprint(FinancialPeriodForm form) {
        try {
            var content = form.getStartsOn() + "\n" + form.getEndsOn() + "\n" + form.getName().strip();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String describe(String name, LocalDate from, LocalDate to) {
        return name + " [" + from + " through " + to + "]";
    }

    public record Period(long id, String name, LocalDate startsOn, LocalDate endsOn, String state,
            long version, OffsetDateTime closedAt, String closeReason) {}

    public record Choice(long id, String name, LocalDate endsOn) {}

    public record Creation(long id, boolean created) {}
}
