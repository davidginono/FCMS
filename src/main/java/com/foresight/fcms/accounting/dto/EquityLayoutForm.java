package com.foresight.fcms.accounting.dto;

import jakarta.validation.constraints.*;
import java.util.*;

/** One item in an immutable, independently reviewed statement layout. */
public class EquityLayoutForm {
    @NotNull private UUID requestKey = UUID.randomUUID();
    @PositiveOrZero private long revision;
    @Size(max=100) private String name = "";
    @Size(max=100) private String nameSw = "";
    @NotNull @Size(max=1000) private List<@Positive Long> accounts = new ArrayList<>();
    private boolean retained;
    @Min(1) @Max(30) private int position = 1;
    @Size(max=30) private String category = "";
    @NotBlank @Size(max=500) private String reason = "";
    private boolean remove;
    public UUID getRequestKey() { return requestKey; }
    public void setRequestKey(UUID v) { requestKey=v; }
    public long getRevision() { return revision; }
    public void setRevision(long v) { revision=v; }
    public String getName() { return name; }
    public void setName(String v) { name=v; }
    public String getNameSw() { return nameSw; }
    public void setNameSw(String v) { nameSw=v; }
    public List<Long> getAccounts() { return accounts; }
    public void setAccounts(List<Long> v) { accounts=v; }
    public boolean getRetained() { return retained; }
    public void setRetained(boolean v) { retained=v; }
    public int getPosition() { return position; }
    public void setPosition(int v) { position=v; }
    public String getCategory() { return category; }
    public void setCategory(String v) { category=v; }
    public String getReason() { return reason; }
    public void setReason(String v) { reason=v; }
    public boolean getRemove() { return remove; }
    public void setRemove(boolean v) { remove=v; }
}
