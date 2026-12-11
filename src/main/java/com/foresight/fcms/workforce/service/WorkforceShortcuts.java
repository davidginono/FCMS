package com.foresight.fcms.workforce.service;

import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.dto.ShortcutWindow;
import com.foresight.fcms.shared.dto.WorkShortcut;
import com.foresight.fcms.workforce.model.WorkKind;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkforceShortcuts {
    private final NamedParameterJdbcTemplate db;
    private final AccessService access;

    public WorkforceShortcuts(NamedParameterJdbcTemplate db, AccessService access) {
        this.db = db;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<WorkShortcut> list(LocalDate start, LocalDate end, boolean reviews, ShortcutWindow window) {
        var actor = access.require("dashboard.read");
        var kinds = Arrays.stream(WorkKind.values()).filter(k -> actor.has(k.claim + ".read"))
                .filter(k -> reviews ? k != WorkKind.TASK && actor.has(k.claim + ".review")
                        && actor.has(k.claim + ".read.all") : actor.has(k.claim + ".write"))
                .map(Enum::name).toList();
        if (kinds.isEmpty()) return List.of();
        var params = new MapSqlParameterSource("actor", actor.id()).addValue("kinds", kinds)
                .addValue("start", start.atStartOfDay()).addValue("until", end.plusDays(1).atStartOfDay())
                .addValue("assignReports", actor.has("staff-report.assign"));
        String eligibility = reviews ? """
                w.status='SUBMITTED' and w.owner_id<>:actor and w.created_by<>:actor
                and w.prepared_by is distinct from :actor and not exists (
                    select 1 from work_participants p where p.work_id=w.id and p.user_id=:actor)
                """ : """
                ((w.kind='TASK' and w.status in ('PLANNED','IN_PROGRESS'))
                  or (w.kind<>'TASK' and w.status in ('DRAFT','REJECTED')))
                and (w.owner_id=:actor or (w.kind='REPORT' and :assignReports and w.created_by=:actor))
                """;
        String query = """
                select w.id,w.subject,w.kind,w.status,w.start_at::date action_date,0 family from work_items w
                where w.kind in (:kinds) and w.start_at<:until and w.end_at>=:start and
                """ + eligibility;
        return db.query(window.page(query, params), params, (r, n) -> {
            var kind = WorkKind.valueOf(r.getString("kind"));
            var state = r.getString("status");
            var action = switch (state) {
                case "PLANNED" -> "work.startAction";
                case "IN_PROGRESS" -> "work.complete";
                case "SUBMITTED" -> "gl.review";
                default -> "common.submit";
            };
            return new WorkShortcut(r.getObject("action_date", LocalDate.class), 0, r.getLong("id"), r.getString("subject"),
                    "overview.type." + kind.name(), state, action, kind.getRoute() + "/" + r.getLong("id"));
        });
    }
}
