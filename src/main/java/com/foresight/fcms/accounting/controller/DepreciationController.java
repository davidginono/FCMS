package com.foresight.fcms.accounting.controller;

import com.foresight.fcms.accounting.dto.DepreciationForm;
import com.foresight.fcms.accounting.service.DepreciationCalculator;
import com.foresight.fcms.accounting.service.FinancialPeriodService;
import com.foresight.fcms.shared.controller.FormErrors;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import com.foresight.fcms.shared.view.ApplicationTimestamps;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping("/accounting/depreciation")
public class DepreciationController {
    private static final String VIEW = "accounting/depreciation";

    private final DepreciationCalculator calculator;
    private final FinancialPeriodService periods;

    public DepreciationController(DepreciationCalculator calculator, FinancialPeriodService periods) {
        this.calculator = calculator;
        this.periods = periods;
    }

    @InitBinder("depreciationForm")
    void fields(WebDataBinder binder) {
        binder.setAllowedFields("cost", "residualValue", "availableOn", "valuationDate", "periodId", "method",
                "usefulLife", "annualRate", "expectedUnits", "quantities[*]", "usageBasis");
        binder.setAutoGrowCollectionLimit(DepreciationForm.MAX_YEARS);
        binder.setIgnoreInvalidFields(true);
    }

    @GetMapping
    public String show(@RequestParam(required = false) Long periodId, HttpServletResponse response, Model model) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var form = new DepreciationForm();
        form.setValuationDate(ApplicationCalendar.today());
        form.setPeriodId(periodId);
        var selected = periodId == null ? null : periods.valuationPeriod(periodId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("depreciationForm", form);
        return page(model, selected);
    }

    @PostMapping
    public String preview(@Valid @ModelAttribute("depreciationForm") DepreciationForm form, BindingResult errors,
            HttpServletResponse response, Model model) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var selected = form.getPeriodId() == null ? null : periods.valuationPeriod(form.getPeriodId()).orElse(null);
        if (form.getPeriodId() != null && selected == null) errors.rejectValue("periodId", "depreciation.error.period");
        var cutoff = form.getPeriodId() == null ? form.getValuationDate() : selected == null ? null : selected.endsOn();
        if (!errors.hasErrors()) {
            try {
                var result = calculator.calculate(form, cutoff);
                model.addAttribute("calculation", result);
                if (result.usageBasis() != null && result.bookValue() == null) {
                    form.setQuantities(new ArrayList<>());
                    form.setUsageBasis(result.usageBasis());
                }
            } catch (IllegalArgumentException e) {
                // Make an absent indexed item bindable so its inline error has a matching input.
                if (form.getMethod() == DepreciationForm.Method.UNITS_OF_PRODUCTION)
                    fillUsageRows(form, calculator.usageWindows(form.getAvailableOn(), cutoff).size());
                FormErrors.reject(errors, e, "error.invalid");
            }
        }
        if (form.getMethod() == DepreciationForm.Method.UNITS_OF_PRODUCTION && form.getUsageBasis() != null) {
            var windows = calculator.usageWindows(form.getAvailableOn(), cutoff);
            fillUsageRows(form, windows.size());
            model.addAttribute("usageWindows", windows);
        }
        return page(model, selected);
    }

    @GetMapping("/choices")
    @ResponseBody
    public Choices choices(@RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "0") int page,
            HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var matches = periods.choices(search, page);
        return new Choices(matches.rows().stream().map(DepreciationController::option).toList(), matches.hasNext());
    }

    private String page(Model model, FinancialPeriodService.Choice selected) {
        var options = new ArrayList<>(periods.choices("", 0).rows().stream().map(DepreciationController::option).toList());
        if (selected != null && options.stream().noneMatch(option -> option.id() == selected.id()))
            options.addFirst(option(selected));
        model.addAttribute("periodOptions", options);
        model.addAttribute("methods", DepreciationForm.Method.values());
        return VIEW;
    }

    private static Option option(FinancialPeriodService.Choice choice) {
        return new Option(choice.id(), choice.name() + " (" + ApplicationTimestamps.date(choice.endsOn()) + ")");
    }

    private static void fillUsageRows(DepreciationForm form, int count) {
        while (form.getQuantities().size() < count) form.getQuantities().add(null);
    }

    public record Option(long id, String name) {}
    public record Choices(List<Option> items, boolean hasNext) {}
}
