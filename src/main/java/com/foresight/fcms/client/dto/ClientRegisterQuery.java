package com.foresight.fcms.client.dto;

import com.foresight.fcms.shared.dto.RegisterQuery;

public class ClientRegisterQuery extends RegisterQuery {
    private String region = "";

    public String getRegion() {
        return region;
    }

    public void setRegion(String value) {
        String trimmed = value == null ? "" : value.strip();
        region = trimmed.substring(0, Math.min(trimmed.length(), 100));
    }
}
