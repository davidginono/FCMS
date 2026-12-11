package com.foresight.fcms.catalog;

import java.util.List;
import java.util.UUID;

/** Only the properties explicitly bound by each form are accepted by the controller. */
public class CatalogForm {
    private String nameEn = "";
    public String getNameEn() { return nameEn; }
    public void setNameEn(String value) { nameEn = value; }

    private String nameSw = "";
    public String getNameSw() { return nameSw; }
    public void setNameSw(String value) { nameSw = value; }

    private String prefix = "";
    public String getPrefix() { return prefix; }
    public void setPrefix(String value) { prefix = value; }

    private long revision = 0;
    public long getRevision() { return revision; }
    public void setRevision(long value) { revision = value; }

    private boolean active = true;
    public boolean getActive() { return active; }
    public void setActive(boolean value) { active = value; }

    private List<Long> typeIds = List.of();
    public List<Long> getTypeIds() { return typeIds; }
    public void setTypeIds(List<Long> value) { typeIds = value; }

    private String scope = "CLIENT";
    public String getScope() { return scope; }
    public void setScope(String value) { scope = value; }

    private String dataType = "TEXT";
    public String getDataType() { return dataType; }
    public void setDataType(String value) { dataType = value; }

    private boolean required = false;
    public boolean getRequired() { return required; }
    public void setRequired(boolean value) { required = value; }

    private String choices = "";
    public String getChoices() { return choices; }
    public void setChoices(String value) { choices = value; }

    private UUID requestKey = UUID.randomUUID();
    public UUID getRequestKey() { return requestKey; }
    public void setRequestKey(UUID value) { requestKey = value; }
    private List<FieldRow> fields = new java.util.ArrayList<>();
    public List<FieldRow> getFields() { return fields; }
    public void setFields(List<FieldRow> value) { fields=value; }

    public static class FieldRow {
        private String nameEn="", nameSw="";
        private Long accountId;
        private boolean feeReceivable, mainFee;
        public boolean isFeeReceivable(){return feeReceivable;}
        public void setFeeReceivable(boolean value){feeReceivable=value;}
        public boolean isMainFee(){return mainFee;}
        public void setMainFee(boolean value){mainFee=value;}
        public String getNameEn(){return nameEn;}
        public void setNameEn(String value){nameEn=value;}
        public String getNameSw(){return nameSw;}
        public void setNameSw(String value){nameSw=value;}
        public Long getAccountId(){return accountId;}
        public void setAccountId(Long value){accountId=value;}
    }
}
