package com.foresight.fcms.accounting.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;

public class ClientAccountMappingForm {
    @NotBlank @Size(max=20) private String category = "saccos";
    @NotBlank @Size(max=20) private String field = "CASH";
    @NotNull @Positive private Long transactionId;
    @NotBlank @Size(max=500) private String reason = "";
    @NotNull private UUID requestKey = UUID.randomUUID();
    public String getCategory() { return category; }
    public void setCategory(String value) { category = value; }
    public String getField() { return field; }
    public void setField(String value) { field = value; }
    public Long getTransactionId() { return transactionId; }
    public void setTransactionId(Long value) { transactionId = value; }
    public String getReason() { return reason; }
    public void setReason(String value) { reason = value; }
    public UUID getRequestKey() { return requestKey; }
    public void setRequestKey(UUID value) { requestKey = value; }
}
