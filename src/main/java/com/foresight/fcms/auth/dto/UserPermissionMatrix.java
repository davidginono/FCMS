package com.foresight.fcms.auth.dto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** Presentation of the existing claim codes as resource rows and action columns. */
public record UserPermissionMatrix(List<String> actions, Map<String, Map<String, String>> rows) {
    private static final List<String> PRIMARY_ACTIONS = List.of(
            "access", "read", "write", "read.all", "lookup", "review", "report", "reverse",
            "setup", "configure", "manage", "export", "import", "assign");

    public static UserPermissionMatrix from(List<String> claims) {
        var rows = new TreeMap<String, Map<String, String>>();
        var actions = new TreeSet<String>();
        for (String claim : claims) {
            int separator = claim.endsWith(".read.all")
                    ? claim.length() - ".read.all".length() : claim.lastIndexOf('.');
            boolean accessClaim = claim.startsWith("workspace.") || separator < 0;
            String resource = accessClaim ? claim : claim.substring(0, separator);
            String action = accessClaim ? "access" : claim.substring(separator + 1);
            rows.computeIfAbsent(resource, key -> new HashMap<>()).put(action, claim);
            actions.add(action);
        }
        var ordered = new ArrayList<>(PRIMARY_ACTIONS);
        ordered.retainAll(actions);
        actions.removeAll(ordered);
        ordered.addAll(actions);
        rows.replaceAll((resource, grants) -> Map.copyOf(grants));
        return new UserPermissionMatrix(List.copyOf(ordered), Collections.unmodifiableMap(rows));
    }
}
