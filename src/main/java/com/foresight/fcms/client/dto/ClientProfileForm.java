package com.foresight.fcms.client.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public class ClientProfileForm {
    private long revision;
    private java.util.Map<String,String> values = new java.util.LinkedHashMap<>();
    public long getRevision() { return revision; }
    public void setRevision(long revision) { this.revision=revision; }
    public java.util.Map<String,String> getValues() { return values; }
    public void setValues(java.util.Map<String,String> values) { this.values=values; }
    @NotBlank @Size(max = 255) private String name;
    private LocalDate entryDate;
    @NotBlank @Size(max = 255) private String region;
    @PositiveOrZero private Integer memberCount;
    @Size(max = 150) private String contactName;
    @Size(max = 40) private String contactPhone;
    @Email @Size(max = 190) private String contactEmail;
    @Pattern(regexp = "PENDING|SIGNED|EXPIRED|^$") private String contractStatus = "PENDING";
    @NotNull @Pattern(regexp = "ACTIVE|INACTIVE") private String operationalStatus = "ACTIVE";
    @PositiveOrZero private long version;

    public String getName() { return name; }
    public void setName(String value) { name = value; }
    public LocalDate getEntryDate() { return entryDate; }
    public void setEntryDate(LocalDate value) { entryDate = value; }
    public String getRegion() { return region; }
    public void setRegion(String value) { region = value; }
    public Integer getMemberCount() { return memberCount; }
    public void setMemberCount(Integer value) { memberCount = value; }
    public String getContactName() { return contactName; }
    public void setContactName(String value) { contactName = value; }
    public String getContactPhone() { return contactPhone; }
    public void setContactPhone(String value) { contactPhone = value; }
    public String getContactEmail() { return contactEmail; }
    public void setContactEmail(String value) { contactEmail = value; }
    public String getContractStatus() { return contractStatus; }
    public void setContractStatus(String value) { contractStatus = value; }
    public String getOperationalStatus() { return operationalStatus; }
    public void setOperationalStatus(String value) { operationalStatus = value; }
    public long getVersion() { return version; }
    public void setVersion(long value) { version = value; }
}
