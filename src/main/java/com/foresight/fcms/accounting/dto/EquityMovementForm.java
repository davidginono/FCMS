package com.foresight.fcms.accounting.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;

public class EquityMovementForm {
    @NotNull private UUID requestKey = UUID.randomUUID();
    @PositiveOrZero private long revision;
    @NotBlank @Size(max=80) private String choice = "";
    @NotBlank @Size(max=500) private String reason = "";
    public UUID getRequestKey() { return requestKey; }
    public void setRequestKey(UUID v) { requestKey=v; }
    public long getRevision() { return revision; }
    public void setRevision(long v) { revision=v; }
    public String getChoice() { return choice; }
    public void setChoice(String v) { choice=v; }
    public String getReason() { return reason; }
    public void setReason(String v) { reason=v; }
}
