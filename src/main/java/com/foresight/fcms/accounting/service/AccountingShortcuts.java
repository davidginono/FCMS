package com.foresight.fcms.accounting.service;

import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.dto.ShortcutWindow;
import com.foresight.fcms.shared.dto.WorkShortcut;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountingShortcuts {
    private final NamedParameterJdbcTemplate db;
    private final AccessService access;

    public AccountingShortcuts(NamedParameterJdbcTemplate db, AccessService access) {
        this.db = db;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<WorkShortcut> list(LocalDate start, LocalDate end, LocalDate today, boolean reviews, ShortcutWindow window) {
        var actor = access.require("dashboard.read");
        if (!actor.has("accounting.read") || !actor.has(reviews ? "accounting.review" : "accounting.write"))
            return List.of();
        boolean office = actor.has("workspace.accounting");
        var params = new MapSqlParameterSource("actor", actor.id()).addValue("start", start)
                .addValue("end", end).addValue("today", today).addValue("sourceRead", actor.has("finance.gl-source.read"));
        String journals = """
                select j.id,j.effective_date action_date,1 family,j.kind,j.state,coalesce(v.number,j.reference) subject,
                       v.number is not null voucher
                from gl_journals j left join gl_vouchers v on v.journal_id=j.id
                where j.effective_date between :start and :end
                  and not exists (select 1 from gl_retired_source_journals x where x.journal_id=j.id)
                """;
        if (reviews) {
            // finance_gl_sources is Finance's published posting-source projection.
            journals += """
                    and j.state='SUBMITTED' and j.maker_id<>:actor and j.effective_date<=:today
                    and not exists (
                        select 1 from gl_source_links l
                        left join finance_gl_sources s on (s.source_kind,s.source_id)=(l.source_kind,l.source_id)
                        left join finance_gl_sources original on (original.source_kind,original.source_id)=(s.reverses_kind,s.reverses_id)
                        where l.journal_id=j.id and (not :sourceRead or s.actor_id is null or s.actor_id=:actor
                            or s.source_state not in ('ACTIVE','REVERSED') or s.source_date is distinct from l.source_date
                            or s.signed_amount is distinct from l.signed_amount
                            or (s.reverses_id is not null and (original.actor_id is null or original.actor_id=:actor
                                or original.source_date is null or original.source_state not in ('ACTIVE','REVERSED')))))
                    """;
        } else {
            journals += " and j.maker_id=:actor and j.state in ('DRAFT','REJECTED')";
        }
        if (office && reviews) journals += """
                 union all
                 select id,effective_date,2,'SMS',state,reference,false from gl_sms_stock_adjustments
                 where effective_date between :start and :end and state='SUBMITTED' and maker_id<>:actor
                """;
        return db.query(window.page(journals, params), params, (r, n) -> {
            long id = r.getLong("id");
            String kind = r.getString("kind");
            boolean sms = r.getInt("family") == 2;
            String path = sms ? "/accounting/vouchers/sms-adjustments/" :
                    office && r.getBoolean("voucher") ? "/accounting/vouchers/" + VoucherService.route(kind) + "/" :
                    "/accounting/journals/";
            return new WorkShortcut(r.getObject("action_date", LocalDate.class), r.getInt("family"), id, r.getString("subject"),
                    sms ? "overview.type.SMS" : "gl.kind." + kind, r.getString("state"),
                    reviews ? "gl.review" : "common.submit", path + id);
        });
    }
}
