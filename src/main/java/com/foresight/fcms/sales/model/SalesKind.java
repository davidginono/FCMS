package com.foresight.fcms.sales.model;

public enum SalesKind {
    PROSPECT("prospects", "sales.prospect"),
    INVOICE("invoices", "sales.invoice");
    private final String workspace;
    private final String claim;

    SalesKind(String workspace, String claim) {
        this.workspace = workspace;
        this.claim = claim;
    }

    public String getRoute() {
        return "/sales/" + workspace;
    }

    public String getClaim() {
        return claim;
    }

    public String getTitle() {
        return claim + ".title";
    }

    public static SalesKind from(String workspace) {
        return switch (workspace) {
            case "prospects" -> PROSPECT;
            case "invoices" -> INVOICE;
            default -> throw new IllegalArgumentException("error.invalid");
        };
    }
}
