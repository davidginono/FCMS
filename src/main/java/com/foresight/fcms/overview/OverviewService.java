package com.foresight.fcms.overview;

import com.foresight.fcms.accounting.service.AccountingShortcuts;
import com.foresight.fcms.accounting.service.FinancialPeriodService;
import com.foresight.fcms.accounting.service.FinancialPeriodService.CurrentPeriod;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.dto.ShortcutWindow;
import com.foresight.fcms.shared.dto.WorkShortcut;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import com.foresight.fcms.workforce.service.WorkforceShortcuts;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OverviewService {
    private final AccessService access;
    private final FinancialPeriodService periods;
    private final WorkforceShortcuts workforce;
    private final AccountingShortcuts accounting;

    public OverviewService(AccessService access, FinancialPeriodService periods, WorkforceShortcuts workforce,
            AccountingShortcuts accounting) {
        this.access = access;
        this.periods = periods;
        this.workforce = workforce;
        this.accounting = accounting;
    }

    public record Queue(List<WorkShortcut> rows, String previous, String next) {}
    public record Overview(CurrentPeriod period, Queue mine, Queue reviews) {}

    public String home() {
        var actor = access.current();
        if (!actor.has("dashboard.read") && actor.has("workspace.admin") && actor.has("iam.user.read"))
            return "/admin/users";
        actor.require("dashboard.read");
        return "/overview";
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Overview read(String mine, String reviews) {
        access.require("dashboard.read");
        var mineWindow = ShortcutWindow.parse(mine);
        var reviewWindow = ShortcutWindow.parse(reviews);
        var today = ApplicationCalendar.today();
        var period = periods.openOn(today).orElse(null);
        if (period == null) return new Overview(null, null, null);
        return new Overview(period, queue(period, today, false, mineWindow), queue(period, today, true, reviewWindow));
    }

    private Queue queue(CurrentPeriod period, LocalDate today, boolean reviews, ShortcutWindow window) {
        var rows = new ArrayList<>(workforce.list(period.startsOn(), period.endsOn(), reviews, window));
        rows.addAll(accounting.list(period.startsOn(), period.endsOn(), today, reviews, window));
        rows.sort(window.before() ? WorkShortcut.ORDER.reversed() : WorkShortcut.ORDER);
        boolean more = rows.size() > ShortcutWindow.SIZE;
        var page = rows.subList(0, Math.min(rows.size(), ShortcutWindow.SIZE));
        var items = List.copyOf(window.before() ? page.reversed() : page);
        if (items.isEmpty()) return new Queue(items, null, null);
        boolean previous = window.before() ? more : window.date() != null;
        boolean next = window.before() ? window.date() != null : more;
        return new Queue(items, previous ? ShortcutWindow.at(items.getFirst(), true) : null,
                next ? ShortcutWindow.at(items.getLast(), false) : null);
    }
}
