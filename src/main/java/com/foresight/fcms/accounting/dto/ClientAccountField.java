package com.foresight.fcms.accounting.dto;

import java.util.*;

/** Client register field contract; annual charges themselves are not received income. */
public enum ClientAccountField {
    CASH("client.amountPaid"), WHT("client.withholdingTax"),
    INSTALL("client.systemInstallFee"), TRAINING("client.trainingFee"), MOBILE("client.androidFee"),
    REINSTALL("client.systemReinstallFee"), SMS("client.bulkSmsFee"), HOSTING("client.hostingFee"),
    ESS("client.essFee"), BACKUP("client.cloudBackupFee"), PROGRAMMER("client.programmerCost"),
    COMMISSION("client.commission"), MOBILE_COST("client.androidCost"), BACKUP_COST("client.cloudBackupCost"),
    CREDIT("client.accounts.credit");

    private final String label;
    ClientAccountField(String label) { this.label = label; }
    public String label() { return label; }
    public boolean expense() { return Set.of(PROGRAMMER, COMMISSION, MOBILE_COST, BACKUP_COST).contains(this); }
    public String kind() { return this == WHT ? "JOURNAL" : expense() ? "PAYMENT" : "RECEIPT"; }
    public boolean supported(String category) {
        return switch (this) {
            case WHT, COMMISSION -> Set.of("saccos", "unions").contains(category);
            case SMS, HOSTING -> Set.of("saccos", "amcos", "unions").contains(category);
            case ESS, BACKUP, MOBILE_COST, BACKUP_COST -> category.equals("saccos");
            case CREDIT -> !category.equals("others");
            default -> true;
        };
    }
    public static List<ClientAccountField> fields(String category) {
        category(category);
        return Arrays.stream(values()).filter(f -> f.supported(category)).toList();
    }
    public static void category(String category) {
        if (!Set.of("saccos", "amcos", "unions", "microfinance", "others").contains(category))
            throw new com.foresight.fcms.shared.validation.FieldValidationException("error.invalid", "category");
    }
    public static ClientAccountField field(String category, String field) {
        category(category);
        try {
            var result = valueOf(field);
            if (result.supported(category)) return result;
        } catch (IllegalArgumentException | NullPointerException ignored) { }
        throw new com.foresight.fcms.shared.validation.FieldValidationException("error.invalid", "field");
    }
}
