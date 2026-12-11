package com.foresight.fcms.modules;

import com.foresight.fcms.accounting.dto.DepreciationForm;
import com.foresight.fcms.accounting.dto.DepreciationForm.Method;
import com.foresight.fcms.accounting.service.DepreciationCalculator;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DepreciationCalculatorTests {
    private final DepreciationCalculator calculator = new DepreciationCalculator();

    @Test
    void straightLineUsesActualLeapYearDaysAndReconcilesDisplayedRows() {
        var form = asset(Method.STRAIGHT_LINE);
        form.setAvailableOn(LocalDate.of(2024, 1, 1));
        assertEquals(amount("11994535.52"), calculator.calculate(form, form.getAvailableOn()).bookValue());
        var annual = calculator.calculate(form, LocalDate.of(2024, 12, 31));
        assertEquals(amount("10000000.00"), annual.bookValue());

        form.setCost(amount("1.00"));
        form.setResidualValue(amount("0.00"));
        form.setUsefulLife(3);
        var result = calculator.calculate(form, LocalDate.of(2030, 12, 31));
        assertEquals(List.of(amount("0.33"), amount("0.34"), amount("0.33")),
                result.rows().stream().map(DepreciationCalculator.Row::depreciation).toList());
        assertEquals(amount("0.00"), result.bookValue());
    }

    @Test
    void reducingBalanceUsesOpeningValueAndProratesTheFinalAdjustment() {
        var form = asset(Method.REDUCING_BALANCE);
        form.setAnnualRate(amount("30"));
        var schedule = calculator.calculate(form, LocalDate.of(2029, 12, 31));
        assertEquals(amount("8400000.00"), schedule.rows().getFirst().closing());
        assertEquals(amount("2520000.00"), schedule.rows().get(1).depreciation());
        assertEquals(amount("881200.00"), schedule.rows().getLast().depreciation());
        assertEquals(amount("2000000.00"), schedule.bookValue());
        assertEquals(amount("2878785.75"), calculator.calculate(form, LocalDate.of(2029, 1, 1)).bookValue());

        form.setAnnualRate(amount("100"));
        var capped = calculator.calculate(form, LocalDate.of(2026, 12, 31));
        assertEquals(amount("2000000.00"), capped.rows().getFirst().closing());
        assertEquals(amount("0.00"), capped.rows().getLast().depreciation());
    }

    @Test
    void usageRowsAreTiedToDatesAndAcceptZeroOrOutputAboveTheEstimate() {
        var form = asset(Method.UNITS_OF_PRODUCTION);
        form.setExpectedUnits(amount("50000"));
        var cutoff = LocalDate.of(2027, 10, 4);
        var prepared = calculator.calculate(form, cutoff);
        assertNull(prepared.bookValue());
        assertEquals(cutoff, prepared.usageWindows().getLast().to());

        form.setUsageBasis(prepared.usageBasis());
        form.setQuantities(List.of(amount("12000"), amount("0")));
        var missing = assertThrows(FieldValidationException.class, () -> calculator.calculate(form, cutoff));
        assertEquals(List.of("quantities[2]"), missing.fields());
        form.setQuantities(List.of(amount("12000"), amount("0"), amount("48000")));
        var result = calculator.calculate(form, cutoff);
        assertEquals(amount("2400000.00"), result.rows().getFirst().depreciation());
        assertEquals(amount("0.00"), result.rows().get(1).depreciation());
        assertEquals(amount("2000000.00"), result.bookValue());
        assertNull(calculator.calculate(form, cutoff.plusDays(1)).bookValue());
    }

    @Test
    void invalidResidualAndDatesAreReportedAtTheirControls() {
        var form = asset(Method.STRAIGHT_LINE);
        form.setResidualValue(amount("12000000.01"));
        var error = assertThrows(FieldValidationException.class, () -> calculator.calculate(form, form.getAvailableOn()));
        assertEquals(List.of("residualValue"), error.fields());
        form.setResidualValue(amount("0"));
        form.setPeriodId(42L);
        error = assertThrows(FieldValidationException.class,
                () -> calculator.calculate(form, form.getAvailableOn().minusDays(1)));
        assertEquals(List.of("periodId"), error.fields());
    }

    private static DepreciationForm asset(Method method) {
        var form = new DepreciationForm();
        form.setMethod(method);
        form.setCost(amount("12000000.00"));
        form.setResidualValue(amount("2000000.00"));
        form.setUsefulLife(5);
        form.setAvailableOn(LocalDate.of(2025, 1, 1));
        return form;
    }

    private static BigDecimal amount(String number) { return new BigDecimal(number); }
}
