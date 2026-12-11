package com.foresight.fcms.finance.service;

import com.foresight.fcms.auth.service.AccessService;
import java.time.LocalDate;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Finance-owned write contract for an accounting period transition. */
@Service
public class FinancePeriodGuardService {
    private final JdbcTemplate db;
    private final AccessService access;

    public FinancePeriodGuardService(JdbcTemplate db, AccessService access) {
        this.db = db;
        this.access = access;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void synchronize(long periodId, LocalDate from, LocalDate to, boolean closing, String reason) {
        var actor = access.require("workspace.accounting");
        actor.require("accounting.read");
        actor.require(closing ? "accounting.period.close" : "accounting.setup");
        // Accounting holds the period row first. Source writes take the shared Finance lock.
        db.queryForList("select pg_advisory_xact_lock(hashtextextended('FCMS_FINANCE_PERIOD_CLOSE',0))");
        int changed = db.update("""
                insert into finance_gl_period_guards(period_id,starts_on,ends_on,closed,changed_by,reason)
                values (?,?,?,?,?,?) on conflict(period_id) do update set
                    closed=excluded.closed, changed_by=excluded.changed_by, reason=excluded.reason,
                    changed_at=clock_timestamp()
                where finance_gl_period_guards.starts_on=excluded.starts_on
                    and finance_gl_period_guards.ends_on=excluded.ends_on
                    and not finance_gl_period_guards.closed
                """, periodId, from, to, closing, actor.id(), reason);
        if (changed != 1) throw new OptimisticLockingFailureException("Financial period guard changed");
    }
}
