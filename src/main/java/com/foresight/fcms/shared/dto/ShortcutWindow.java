package com.foresight.fcms.shared.dto;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/** Seek paging shared by the bounded workforce and accounting projections. */
public record ShortcutWindow(boolean before, LocalDate date, int family, long id) {
    public static final int SIZE = 8;

    public static ShortcutWindow parse(String token) {
        if (token == null || token.isEmpty()) return new ShortcutWindow(false, null, 0, 0);
        if (!token.matches("[ab]/[0-9]{4}-[0-9]{2}-[0-9]{2}/[0-2]/[1-9][0-9]{0,18}"))
            throw new IllegalArgumentException("error.invalid");
        var parts = token.split("/");
        try {
            return new ShortcutWindow(parts[0].equals("b"), LocalDate.parse(parts[1]),
                    Integer.parseInt(parts[2]), Long.parseLong(parts[3]));
        } catch (DateTimeParseException | NumberFormatException e) {
            throw new IllegalArgumentException("error.invalid");
        }
    }

    public static String at(WorkShortcut row, boolean before) {
        return (before ? "b/" : "a/") + row.date() + "/" + row.family() + "/" + row.id();
    }

    public String page(String projection, MapSqlParameterSource params) {
        String where = "";
        if (date != null) {
            params.addValue("cursorDate", date).addValue("cursorFamily", family).addValue("cursorId", id);
            where = " where (action_date,family,id) " + (before ? "<" : ">") + " (:cursorDate,:cursorFamily,:cursorId)";
        }
        params.addValue("limit", SIZE + 1);
        return "select * from (" + projection + ") items" + where
                + (before ? " order by action_date desc,family desc,id desc" : " order by action_date,family,id") + " limit :limit";
    }
}
