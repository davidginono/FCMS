package com.foresight.fcms.shared.dto;

import java.time.LocalDate;
import java.util.Comparator;

/** Read-only shortcut from an owning workflow. Family breaks ties across independent record IDs. */
public record WorkShortcut(LocalDate date, int family, long id, String subject, String type,
        String state, String nextAction, String href) {
    public static final Comparator<WorkShortcut> ORDER = Comparator.comparing(WorkShortcut::date)
            .thenComparingInt(WorkShortcut::family).thenComparingLong(WorkShortcut::id);
}
