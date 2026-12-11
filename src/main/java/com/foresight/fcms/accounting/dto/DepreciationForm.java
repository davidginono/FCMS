package com.foresight.fcms.accounting.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;

public class DepreciationForm {
    public static final int MAX_YEARS = 100;

    public enum Method { STRAIGHT_LINE, REDUCING_BALANCE, UNITS_OF_PRODUCTION }

    @NotNull private BigDecimal cost;
    @NotNull private BigDecimal residualValue;
    @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate availableOn;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate valuationDate;
    private Long periodId;
    @NotNull private Method method = Method.STRAIGHT_LINE;
    private Integer usefulLife;
    private BigDecimal annualRate;
    private BigDecimal expectedUnits;
    @Size(max = MAX_YEARS) private List<BigDecimal> quantities = new ArrayList<>();
    private String usageBasis;

    public BigDecimal getCost() { return cost; }
    public void setCost(BigDecimal cost) { this.cost = cost; }
    public BigDecimal getResidualValue() { return residualValue; }
    public void setResidualValue(BigDecimal value) { this.residualValue = value; }
    public LocalDate getAvailableOn() { return availableOn; }
    public void setAvailableOn(LocalDate date) { this.availableOn = date; }
    public LocalDate getValuationDate() { return valuationDate; }
    public void setValuationDate(LocalDate date) { this.valuationDate = date; }
    public Long getPeriodId() { return periodId; }
    public void setPeriodId(Long periodId) { this.periodId = periodId; }
    public Method getMethod() { return method; }
    public void setMethod(Method method) { this.method = method; }
    public Integer getUsefulLife() { return usefulLife; }
    public void setUsefulLife(Integer years) { this.usefulLife = years; }
    public BigDecimal getAnnualRate() { return annualRate; }
    public void setAnnualRate(BigDecimal rate) { this.annualRate = rate; }
    public BigDecimal getExpectedUnits() { return expectedUnits; }
    public void setExpectedUnits(BigDecimal units) { this.expectedUnits = units; }
    public List<BigDecimal> getQuantities() { return quantities; }
    public void setQuantities(List<BigDecimal> quantities) { this.quantities = quantities; }
    public String getUsageBasis() { return usageBasis; }
    public void setUsageBasis(String basis) { this.usageBasis = basis; }
}
