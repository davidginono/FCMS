package com.foresight.fcms.accounting.service;

import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.time.LocalDate;
import java.util.Map;
import com.foresight.fcms.shared.dto.RegisterPage;
import com.foresight.fcms.shared.dto.RegisterQuery;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SmsStockAdjustmentService {
    public record Adjustment(long id, LocalDate date, String reference, String reason, long units, String state,
            long makerId, Long checkerId, Long reversesId, UUID requestKey) {}

    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;

    public SmsStockAdjustmentService(JdbcTemplate db, AccessService access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public RegisterPage<Adjustment> pending(RegisterQuery query) {
        access.require("accounting.read");
        query.validate();
        String order = query.order(Map.of("reference","reference","date","effective_date","units","units_delta"));
        return RegisterPage.of(db.query("""
                select * from gl_sms_stock_adjustments where state='SUBMITTED' and lower(reference) like ? escape '!'
                  and (?::date is null or effective_date>=?) and (?::date is null or effective_date<=?)
                order by
                """ + order + " limit ? offset ?", this::row, query.pattern(), query.getFrom(), query.getFrom(),
                query.getTo(), query.getTo(), query.getSize()+1, query.offset()), query);
    }

    @Transactional(readOnly = true)
    public Adjustment find(long id) {
        access.require("accounting.read");
        return load(id, false);
    }

    @Transactional
    public long submit(LocalDate date, String reference, String reason, long units, UUID key, Long reverses) {
        access.require("accounting.read");
        var actor = access.require("accounting.write");
        if (date == null || date.isAfter(ApplicationCalendar.today())) throw new FieldValidationException("error.invalid","date");
        reference = required(reference,100,"reference");
        reason = required(reason,500,"reason");
        if (key == null) throw new FieldValidationException("error.required","requestKey");
        db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","FCMS_SMS/" + actor.id() + "/" + key);
        if (reverses != null) {
            access.require("accounting.reverse");
            var original = load(reverses,true);
            if (original.reversesId() != null || original.makerId() == actor.id() || !original.state().equals("POSTED")
                    || date.isBefore(original.date())) throw new FieldValidationException("error.invalid","date");
            units = -original.units();
        }
        if (units == 0 || units < -1_000_000_000 || units > 1_000_000_000)
            throw new FieldValidationException("error.invalid","units");
        var previous = db.query("select * from gl_sms_stock_adjustments where maker_id=? and request_key=?",
                this::row, actor.id(),key);
        if (!previous.isEmpty()) {
            var record = previous.getFirst();
            if (!record.date().equals(date) || !record.reference().equals(reference) || !record.reason().equals(reason)
                    || record.units()!=units || !Objects.equals(record.reversesId(),reverses))
                throw new IllegalArgumentException("error.conflict");
            return record.id();
        }
        long id = db.queryForObject("""
                insert into gl_sms_stock_adjustments(effective_date,reference,reason,units_delta,reverses_id,maker_id,request_key)
                values(?,?,?,?,?,?,?) returning id
                """,Long.class,date,reference,reason,units,reverses,actor.id(),key);
        audit.record(actor.id(),"accounting.sms.submit","gl_sms_stock_adjustments",id,"Stock adjustment submitted");
        return id;
    }

    @Transactional
    public void review(long id, boolean post, String reason) {
        access.require("accounting.read");
        var reviewer = access.require("accounting.review");
        reason = required(reason,500,"reason");
        var entry = load(id,true);
        if (!entry.state().equals("SUBMITTED") || entry.makerId() == reviewer.id())
            throw new IllegalArgumentException("error.conflict");
        Long remaining = null;
        if (post) {
            long stock = db.queryForObject("select units from ledger_accounts where kind='BULK' for update",Long.class);
            remaining = Math.addExact(stock,entry.units());
            if (remaining < 0) throw new FieldValidationException("error.insufficient","units");
            db.update("update ledger_accounts set units=?,version=version+1 where kind='BULK'",remaining);
        }
        db.update("update gl_sms_stock_adjustments set state=?,checker_id=?,check_reason=?,units_after=? where id=?",
                post ? "POSTED" : "REJECTED",reviewer.id(),reason,remaining,id);
        audit.record(reviewer.id(),post ? "accounting.sms.post" : "accounting.sms.reject",
                "gl_sms_stock_adjustments",id,"Stock adjustment reviewed");
    }

    private Adjustment load(long id, boolean lock) {
        return db.query("select * from gl_sms_stock_adjustments where id=?" + (lock ? " for update" : ""),this::row,id)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("error.missing"));
    }

    private Adjustment row(java.sql.ResultSet r,int index) throws java.sql.SQLException {
        return new Adjustment(r.getLong("id"),r.getObject("effective_date",LocalDate.class),r.getString("reference"),
                r.getString("reason"),r.getLong("units_delta"),r.getString("state"),r.getLong("maker_id"),
                r.getObject("checker_id",Long.class),r.getObject("reverses_id",Long.class),r.getObject("request_key",UUID.class));
    }

    private static String required(String value,int max,String field) {
        if (value == null || value.isBlank() || value.length()>max) throw new FieldValidationException("error.required",field);
        return value.trim();
    }
}
