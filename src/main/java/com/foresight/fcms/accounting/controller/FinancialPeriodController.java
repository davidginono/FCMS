package com.foresight.fcms.accounting.controller;

import com.foresight.fcms.accounting.dto.FinancialPeriodForm;
import com.foresight.fcms.accounting.service.FinancialPeriodService;
import com.foresight.fcms.shared.controller.FormErrors;
import com.foresight.fcms.shared.controller.ResourceFeedback;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping(FinancialPeriodController.BASE)
public class FinancialPeriodController {
    static final String BASE = "/accounting/config/periods";
    private static final String FORM = "accounting/periods/form";
    private static final String TRANSITION = "accounting/periods/transition";
    private static final String CAN_TRANSITION = "(#action == 'close' and hasAuthority('accounting.period.close'))"
            + " or (#action == 'open' and hasAuthority('accounting.setup'))";

    private final FinancialPeriodService periods;

    public FinancialPeriodController(FinancialPeriodService periods) {
        this.periods = periods;
    }

    @InitBinder("periodForm")
    void periodFields(WebDataBinder binder) {
        binder.setAllowedFields("name", "startsOn", "endsOn", "version", "requestKey");
    }

    @InitBinder("transitionForm")
    void transitionFields(WebDataBinder binder) {
        binder.setAllowedFields("version", "reason");
    }

    @GetMapping
    public String register(@ModelAttribute("query") RegisterQuery query, Model model) {
        model.addAttribute("records", periods.register(query));
        model.addAttribute("baseUrl", BASE);
        model.addAttribute("resourceKey", "financial-periods");
        model.addAttribute("hideDateFilters", true);
        model.addAttribute("registerStatuses", List.of("DRAFT", "OPEN", "CLOSED"));
        return "accounting/periods/register";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('accounting.setup')")
    public String newDraft(Model model) {
        var form = new FinancialPeriodForm();
        form.setRequestKey(UUID.randomUUID());
        model.addAttribute("periodForm", form);
        return FORM;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('accounting.setup')")
    public String create(@Valid @ModelAttribute("periodForm") FinancialPeriodForm form, BindingResult errors,
            RedirectAttributes redirect) {
        if (!errors.hasErrors()) {
            try {
                var result = periods.create(form);
                return result.created()
                        ? ResourceFeedback.success(redirect, BASE, "period.feedback.draft", BASE + "/" + result.id())
                        : ResourceFeedback.info(redirect, BASE + "/" + result.id(), "period.feedback.exists");
            } catch (IllegalArgumentException e) {
                FormErrors.reject(errors, e, e.getMessage());
            }
        }
        return FORM;
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable long id, Model model) {
        var period = periods.find(id);
        model.addAttribute("period", period);
        model.addAttribute("breadcrumbCurrentText", period.name());
        model.addAttribute("pastEnd", period.endsOn().isBefore(ApplicationCalendar.today()));
        return "accounting/periods/detail";
    }

    @GetMapping("/{id}/edit")
    @PreAuthorize("hasAuthority('accounting.setup')")
    public String editDraft(@PathVariable long id, Model model) {
        var period = periods.draftForEdit(id);
        var form = new FinancialPeriodForm();
        form.setName(period.name());
        form.setStartsOn(period.startsOn());
        form.setEndsOn(period.endsOn());
        form.setVersion(period.version());
        model.addAttribute("periodForm", form);
        return editPage(model, period);
    }

    @PostMapping("/{id}/edit")
    @PreAuthorize("hasAuthority('accounting.setup')")
    public String edit(@PathVariable long id, @Valid @ModelAttribute("periodForm") FinancialPeriodForm form,
            BindingResult errors, Model model, RedirectAttributes redirect) {
        if (!errors.hasErrors()) {
            try {
                String destination = BASE + "/" + id;
                return periods.edit(id, form)
                        ? ResourceFeedback.success(redirect, destination, "feedback.saved", null)
                        : ResourceFeedback.info(redirect, destination, "period.feedback.unchanged");
            } catch (OptimisticLockingFailureException e) {
                errors.reject("error.stale");
            } catch (IllegalArgumentException e) {
                FormErrors.reject(errors, e, "error.invalid");
            }
        }
        return editPage(model, periods.find(id));
    }

    @GetMapping("/{id}/{action:open|close}")
    @PreAuthorize(CAN_TRANSITION)
    public String confirm(@PathVariable long id, @PathVariable String action, Model model) {
        var period = periods.find(id);
        var form = new TransitionForm();
        form.setVersion(period.version());
        model.addAttribute("transitionForm", form);
        return transitionPage(model, period, action);
    }

    @PostMapping("/{id}/{action:open|close}")
    @PreAuthorize(CAN_TRANSITION)
    public String transition(@PathVariable long id, @PathVariable String action,
            @Valid @ModelAttribute("transitionForm") TransitionForm form, BindingResult errors,
            Model model, RedirectAttributes redirect) {
        boolean closing = action.equals("close");
        if (!errors.hasErrors()) {
            try {
                periods.transition(id, form.getVersion(), closing, form.getReason());
                return ResourceFeedback.success(redirect, BASE + "/" + id,
                        closing ? "period.feedback.closed" : "period.feedback.opened", null);
            } catch (OptimisticLockingFailureException e) {
                errors.reject("error.stale");
            } catch (IllegalArgumentException e) {
                FormErrors.reject(errors, e, e.getMessage());
            } catch (DataAccessException e) {
                if (!(e.getMostSpecificCause() instanceof SQLException sql)) throw e;
                String message = switch (sql.getSQLState()) {
                    case "23P01" -> "period.error.overlap";
                    case "P6501" -> "period.error.pendingJournals";
                    case "P6502" -> "period.error.books";
                    case "P6503" -> "period.error.coverage";
                    default -> null;
                };
                if (message == null) throw e;
                errors.reject(message);
            }
        }
        return transitionPage(model, periods.find(id), action);
    }

    private static String editPage(Model model, FinancialPeriodService.Period period) {
        model.addAttribute("period", period);
        model.addAttribute("editing", true);
        return FORM;
    }

    private static String transitionPage(Model model, FinancialPeriodService.Period period, String action) {
        boolean closing = action.equals("close");
        model.addAttribute("period", period);
        model.addAttribute("periodAction", action);
        model.addAttribute("breadcrumbCurrent", closing ? "period.close" : "period.open");
        model.addAttribute("eligible", closing ? period.state().equals("OPEN")
                && period.endsOn().isBefore(ApplicationCalendar.today()) : period.state().equals("DRAFT"));
        return TRANSITION;
    }

    public static class TransitionForm {
        @NotNull private Long version;
        @NotBlank @Size(max = 500) private String reason;

        public Long getVersion() { return version; }
        public void setVersion(Long version) { this.version = version; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
    }
}
