package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.DepreciationForm;
import com.foresight.fcms.accounting.dto.DepreciationForm.Method;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DepreciationCalculator {
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal MAX_MONEY = new BigDecimal("999999999999999.99");
    private static final BigDecimal MAX_UNITS = new BigDecimal("999999999999.999");
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);

    public Calculation calculate(DepreciationForm form, LocalDate cutoff) {
        var method = form.getMethod();
        if (method == null) throw new FieldValidationException("error.invalid", "method");
        var cost = form.getCost();
        if (!decimalInRange(cost, MAX_MONEY, 2) || cost.signum() == 0)
            throw new FieldValidationException("depreciation.error.cost", "cost");
        var residual = form.getResidualValue();
        if (!decimalInRange(residual, cost, 2))
            throw new FieldValidationException("depreciation.error.residual", "residualValue");
        var start = form.getAvailableOn();
        if (!validDate(start)) throw new FieldValidationException("error.dates", "availableOn");
        String cutoffField = form.getPeriodId() == null ? "valuationDate" : "periodId";
        if (!validDate(cutoff) || cutoff.isBefore(start))
            throw new FieldValidationException("depreciation.error.cutoff", cutoffField);

        boolean byUsage = method == Method.UNITS_OF_PRODUCTION;
        int years = byUsage ? DepreciationForm.MAX_YEARS : usefulLife(form.getUsefulLife());
        var expectedUnits = form.getExpectedUnits();
        if (byUsage && (!decimalInRange(expectedUnits, MAX_UNITS, 3) || expectedUnits.signum() == 0))
            throw new FieldValidationException("depreciation.error.expectedUnits", "expectedUnits");
        if (method == Method.REDUCING_BALANCE
                && (!decimalInRange(form.getAnnualRate(), PERCENT, 4) || form.getAnnualRate().signum() == 0))
            throw new FieldValidationException("depreciation.error.rate", "annualRate");
        if (byUsage && !cutoff.isBefore(start.plusYears(years)))
            throw new FieldValidationException("depreciation.error.usageHorizon", cutoffField);

        var windows = windows(start, cutoff, years);
        String basis = byUsage ? start + "/" + cutoff : null;
        boolean prepared = basis != null && basis.equals(form.getUsageBasis());
        if (byUsage && !prepared) return new Calculation(cutoff, basis, windows, List.of(), null);
        if (byUsage && form.getQuantities().size() > windows.size())
            throw new FieldValidationException("depreciation.error.usageRows", "quantities");

        BigDecimal depreciable = cost.subtract(residual);
        BigDecimal accumulated = BigDecimal.ZERO;
        var rows = new ArrayList<Row>(windows.size());
        for (int i = 0; i < windows.size(); i++) {
            var window = windows.get(i);
            BigDecimal remaining = depreciable.subtract(accumulated);
            BigDecimal charge;
            if (byUsage) {
                var quantity = i < form.getQuantities().size() ? form.getQuantities().get(i) : null;
                if (!decimalInRange(quantity, MAX_UNITS, 3))
                    throw new FieldValidationException("depreciation.error.actualUnits", "quantities[" + i + "]");
                charge = depreciable.multiply(quantity, PRECISION).divide(expectedUnits, PRECISION);
            } else {
                BigDecimal fullYear = switch (method) {
                    case STRAIGHT_LINE -> i + 1 == years ? remaining : depreciable.divide(BigDecimal.valueOf(years), PRECISION);
                    case REDUCING_BALANCE -> i + 1 == years ? remaining
                            : cost.subtract(accumulated).multiply(form.getAnnualRate().movePointLeft(2), PRECISION).min(remaining);
                    case UNITS_OF_PRODUCTION -> throw new IllegalStateException();
                };
                long elapsed = ChronoUnit.DAYS.between(window.from(), window.to()) + 1;
                long total = ChronoUnit.DAYS.between(window.from(), start.plusYears(i + 1));
                charge = fullYear.multiply(BigDecimal.valueOf(elapsed), PRECISION).divide(BigDecimal.valueOf(total), PRECISION);
            }
            var opening = cost.subtract(money(accumulated));
            accumulated = accumulated.add(charge.min(remaining));
            var displayedAccumulated = money(accumulated);
            var closing = cost.subtract(displayedAccumulated);
            rows.add(new Row(window, money(opening), money(opening.subtract(closing)), displayedAccumulated, money(closing)));
        }
        return new Calculation(cutoff, basis, windows, List.copyOf(rows), rows.getLast().closing());
    }

    public List<Window> usageWindows(LocalDate start, LocalDate cutoff) {
        if (!validDate(start) || !validDate(cutoff) || cutoff.isBefore(start)
                || !cutoff.isBefore(start.plusYears(DepreciationForm.MAX_YEARS))) return List.of();
        return windows(start, cutoff, DepreciationForm.MAX_YEARS);
    }

    private static List<Window> windows(LocalDate start, LocalDate cutoff, int years) {
        var windows = new ArrayList<Window>();
        for (int i = 0; i < years && !start.plusYears(i).isAfter(cutoff); i++) {
            var end = start.plusYears(i + 1).minusDays(1);
            windows.add(new Window(start.plusYears(i), end.isAfter(cutoff) ? cutoff : end));
        }
        return List.copyOf(windows);
    }

    private static int usefulLife(Integer years) {
        if (years == null || years < 1 || years > DepreciationForm.MAX_YEARS)
            throw new FieldValidationException("depreciation.error.life", "usefulLife");
        return years;
    }

    private static boolean validDate(LocalDate value) {
        return value != null && value.getYear() >= 1 && value.getYear() <= 9999;
    }

    private static boolean decimalInRange(BigDecimal value, BigDecimal max, int scale) {
        return value != null && value.scale() >= 0 && value.scale() <= scale
                && value.signum() >= 0 && value.compareTo(max) <= 0;
    }

    private static BigDecimal money(BigDecimal value) { return value.setScale(2, RoundingMode.HALF_UP); }

    public record Window(LocalDate from, LocalDate to) {}
    public record Row(Window window, BigDecimal opening, BigDecimal depreciation, BigDecimal accumulated,
            BigDecimal closing) {}
    public record Calculation(LocalDate cutoff, String usageBasis, List<Window> usageWindows, List<Row> rows,
            BigDecimal bookValue) {}
}
