package com.foresight.fcms.accounting.dto;

import jakarta.validation.constraints.*;

public class ClientAccountReviewForm {
    @PositiveOrZero private long version;
    @NotBlank @Size(max=500) private String reason = "";
    public long getVersion() { return version; }
    public void setVersion(long value) { version = value; }
    public String getReason() { return reason; }
    public void setReason(String value) { reason = value; }
}
