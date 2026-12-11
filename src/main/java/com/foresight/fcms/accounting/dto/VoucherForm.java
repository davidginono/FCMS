package com.foresight.fcms.accounting.dto;

public class VoucherForm {
        private boolean equity;
        public boolean getEquity() { return equity; }
        public void setEquity(boolean value) { equity=value; }
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Size(max=80)
        private String equityChoice = "";
        public String getEquityChoice() { return equityChoice; }
        public void setEquityChoice(String value) { equityChoice=value; }
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Size(max=500)
        private String equityReason = "";
        public String getEquityReason() { return equityReason; }
        public void setEquityReason(String value) { equityReason=value; }
        public String getActivityChoice() { return equity ? "EQUITY" : activityId==null ? "" : activityId.toString(); }
        public void setActivityChoice(String value) {
            equity="EQUITY".equals(value);
            activityId=equity || value==null || value.isBlank()?null:Long.valueOf(value);
        }
        private boolean pettyCashExpense;
        public boolean getPettyCashExpense() { return pettyCashExpense; }
        public void setPettyCashExpense(boolean value) { pettyCashExpense=value; }
        @jakarta.validation.constraints.NotNull
        private java.util.UUID requestKey = java.util.UUID.randomUUID();
        public java.util.UUID getRequestKey() { return requestKey; }
        public void setRequestKey(java.util.UUID value) { requestKey=value; }
        @jakarta.validation.constraints.NotNull
        private java.time.LocalDate date = com.foresight.fcms.shared.time.ApplicationCalendar.today();
        public java.time.LocalDate getDate() { return date; }
        public void setDate(java.time.LocalDate value) { date=value; }
        @jakarta.validation.constraints.Size(max=255)
        private String party = "";
        public String getParty() { return party; }
        public void setParty(String value) { party=value; }
        @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=100)
        private String reference = "";
        public String getReference() { return reference; }
        public void setReference(String value) { reference=value; }
        @jakarta.validation.constraints.Size(max=1000)
        private String description = "";
        public String getDescription() { return description; }
        public void setDescription(String value) { description=value; }
        @jakarta.validation.constraints.Size(max=200)
        private String evidenceReference = "";
        public String getEvidenceReference() { return evidenceReference; }
        public void setEvidenceReference(String value) { evidenceReference=value; }
        @jakarta.validation.constraints.Size(max=60)
        private String clientKey = "";
        @jakarta.validation.constraints.Pattern(regexp = "[a-z][a-z0-9-]{0,31}|^$")
        private String clientCategory = "";
        @jakarta.validation.constraints.Positive
        private Long financialYearId;
        public String getClientCategory() { return clientCategory; }
        public void setClientCategory(String value) { clientCategory = value; }
        public Long getFinancialYearId() { return financialYearId; }
        public void setFinancialYearId(Long value) { financialYearId = value; }
        public String getClientKey() { return clientKey; }
        public void setClientKey(String value) { clientKey=value; }
        @jakarta.validation.constraints.Positive
        private Long activityId = null;
        public Long getActivityId() { return activityId; }
        public void setActivityId(Long value) { activityId=value; }
        @jakarta.validation.constraints.Positive
        private Long moneyAccountId = null;
        public Long getMoneyAccountId() { return moneyAccountId; }
        public void setMoneyAccountId(Long value) { moneyAccountId=value; }
        private boolean chartFlow;
        public boolean isChartFlow(){return chartFlow;}
        public void setChartFlow(boolean value){chartFlow=value;}
        @jakarta.validation.constraints.Pattern(regexp="NONE|OPERATING|INVESTING|FINANCING|INTERNAL")
        private String cashFlow = "NONE";
        public String getCashFlow() { return cashFlow; }
        public void setCashFlow(String value) { cashFlow=value; }
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Size(min=1,max=50) @jakarta.validation.Valid
        private java.util.List<Row> rows = new java.util.ArrayList<>(java.util.List.of(new Row()));
        public java.util.List<Row> getRows() { return rows; }
        public void setRows(java.util.List<Row> value) { rows=value; }
    public static class Row {
        @jakarta.validation.constraints.Positive private Long cashAccountId;
        public Long getCashAccountId(){return cashAccountId;}
        public void setCashAccountId(Long value){cashAccountId=value;}
        private Long activityId;
        @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(1000000000L)
        private long smsUnits;
        public long getSmsUnits() { return smsUnits; }
        public void setSmsUnits(long value) { smsUnits = value; }
        public Long getActivityId() { return activityId; }
        public void setActivityId(Long value) { activityId = value; }

        public String getTransactionChoice() {
            return mappingId == null ? "" : mappingId + ":" + component;
        }
        public void setTransactionChoice(String value) {
            if (value == null || value.isBlank()) {
                mappingId = null;
                component = "TOTAL";
                return;
            }
            if (!value.matches("[1-9][0-9]{0,17}:(TOTAL|PRINCIPAL|INTEREST|FEES|TAX)"))
                throw new IllegalArgumentException("error.invalid");
            int separator = value.indexOf(':');
            mappingId = Long.valueOf(value.substring(0, separator));
            component = value.substring(separator + 1);
        }

        @jakarta.validation.constraints.Positive
        private Long mappingId = null;
        public Long getMappingId() { return mappingId; }
        public void setMappingId(Long value) { mappingId=value; }
        @jakarta.validation.constraints.Pattern(regexp="TOTAL|PRINCIPAL|INTEREST|FEES|TAX")
        private String component = "TOTAL";
        public String getComponent() { return component; }
        public void setComponent(String value) { component=value; }
        // Configured rows may use their approved transaction name; manual narration is required by the service.
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Size(max=500)
        private String description = "";
        public String getDescription() { return description; }
        public void setDescription(String value) { description=value; }
        // Required for a configured/legacy pair; explicit-entry totals are derived by the service.
        @jakarta.validation.constraints.DecimalMin("0.01") @jakarta.validation.constraints.Digits(integer=12,fraction=2)
        private java.math.BigDecimal amount = null;
        public java.math.BigDecimal getAmount() { return amount; }
        public void setAmount(java.math.BigDecimal value) { amount=value; }
        @jakarta.validation.constraints.Positive
        private Long debitAccountId = null;
        public Long getDebitAccountId() { return debitAccountId; }
        public void setDebitAccountId(Long value) { debitAccountId=value; }
        @jakarta.validation.constraints.Positive
        private Long creditAccountId = null;
        public Long getCreditAccountId() { return creditAccountId; }
        public void setCreditAccountId(Long value) { creditAccountId=value; }
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Size(max=50) @jakarta.validation.Valid
        private java.util.List<Entry> entries = new java.util.ArrayList<>();
        public java.util.List<Entry> getEntries() { return entries; }
        public void setEntries(java.util.List<Entry> value) { entries=value; }
    }
    public static class Entry {
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Pattern(regexp="DEBIT|CREDIT")
        private String side;
        public String getSide() { return side; }
        public void setSide(String value) { side=value; }
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive
        private Long accountId;
        public Long getAccountId() { return accountId; }
        public void setAccountId(Long value) { accountId=value; }
        @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.DecimalMin("0.01") @jakarta.validation.constraints.Digits(integer=12,fraction=2)
        private java.math.BigDecimal amount;
        public java.math.BigDecimal getAmount() { return amount; }
        public void setAmount(java.math.BigDecimal value) { amount=value; }
    }
}
