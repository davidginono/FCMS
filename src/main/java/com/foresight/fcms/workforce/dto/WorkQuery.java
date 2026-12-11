package com.foresight.fcms.workforce.dto;

import com.foresight.fcms.shared.dto.RegisterQuery;

/** Date basis is explicit so task creation-date reporting preserves existing start-date callers. */
public class WorkQuery extends RegisterQuery {
    private String dateBasis = "START";
    private String clientKey;

    public String getClientKey() { return clientKey; }

    public void setClientKey(String value) {
        if (value != null && !value.matches("|(saccos|amcos|unions|microfinance|others|type-[0-9]+):[1-9][0-9]{0,17}"))
            throw new IllegalArgumentException("error.invalid");
        clientKey = value == null || value.isBlank() ? null : value;
    }

    public String getDateBasis() {
        return dateBasis;
    }

    public void setDateBasis(String value) {
        if (!java.util.Set.of("START", "CREATED").contains(value))
            throw new IllegalArgumentException("error.invalid");
        dateBasis = value;
    }
}
