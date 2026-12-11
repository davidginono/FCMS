package com.foresight.fcms.accounting.controller;

import com.foresight.fcms.accounting.service.SmsStockAdjustmentService;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.shared.controller.FormErrors;
import com.foresight.fcms.shared.controller.ResourceFeedback;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/accounting/vouchers/sms-adjustments")
public class SmsStockAdjustmentController {
    private static final String BASE = "/accounting/vouchers/sms-adjustments";
    private final SmsStockAdjustmentService adjustments;

    public SmsStockAdjustmentController(SmsStockAdjustmentService adjustments) { this.adjustments = adjustments; }

    public static class Form {
        private LocalDate date = ApplicationCalendar.today();
        private String reference;
        private String reason;
        private long units;
        private Long reversesId;
        private UUID requestKey = UUID.randomUUID();
        public LocalDate getDate() { return date; }
        public void setDate(LocalDate value) { date = value; }
        public String getReference() { return reference; }
        public void setReference(String value) { reference = value; }
        public String getReason() { return reason; }
        public void setReason(String value) { reason = value; }
        public long getUnits() { return units; }
        public void setUnits(long value) { units = value; }
        public Long getReversesId() { return reversesId; }
        public void setReversesId(Long value) { reversesId = value; }
        public UUID getRequestKey() { return requestKey; }
        public void setRequestKey(UUID value) { requestKey = value; }
    }

    @GetMapping
    public String pending(@ModelAttribute("query") RegisterQuery query, Model model) {
        model.addAttribute("baseUrl", BASE);
        model.addAttribute("resourceKey", "sms-adjustments");
        model.addAttribute("records", adjustments.pending(query));
        return "accounting/vouchers/sms-adjustments";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('accounting.write')")
    public String create(@RequestParam(required=false) Long reversesId, Model model) {
        var form = new Form();
        if (reversesId != null) {
            var original = adjustments.find(reversesId);
            form.setReversesId(reversesId);
            form.setUnits(-original.units());
        }
        model.addAttribute("stockForm",form);
        return "accounting/vouchers/sms-adjustments";
    }

    @PostMapping
    @PreAuthorize("hasAuthority('accounting.write')")
    public String submit(@ModelAttribute("stockForm") Form form, BindingResult errors, RedirectAttributes redirect) {
        if (!errors.hasErrors()) {
            try {
                long id = adjustments.submit(form.getDate(),form.getReference(),form.getReason(),form.getUnits(),
                        form.getRequestKey(),form.getReversesId());
                return ResourceFeedback.success(redirect,BASE,"feedback.voucherSubmitted",BASE + "/" + id);
            } catch (IllegalArgumentException failure) {
                FormErrors.reject(errors,failure,"error.conflict");
            } catch (org.springframework.dao.DataAccessException failure) {
                FormErrors.conflict(errors,failure,java.util.Map.of());
            }
        }
        return "accounting/vouchers/sms-adjustments";
    }

    @GetMapping("/{id:[0-9]+}")
    public String detail(@PathVariable long id,Model model) {
        model.addAttribute("adjustment",adjustments.find(id));
        return "accounting/vouchers/sms-adjustments";
    }

    @PostMapping("/{id:[0-9]+}/review")
    @PreAuthorize("hasAuthority('accounting.review')")
    public String review(@PathVariable long id,@RequestParam String action,@RequestParam String reason,
            Model model, RedirectAttributes redirect) {
        if (!java.util.Set.of("post","reject").contains(action)) throw new IllegalArgumentException("error.invalid");
        try {
            adjustments.review(id,action.equals("post"),reason);
            return ResourceFeedback.success(redirect,BASE + "/" + id,"feedback.saved",null);
        } catch (IllegalArgumentException failure) {
            model.addAttribute("reviewError",failure instanceof FieldValidationException ? failure.getMessage() : "error.conflict");
            return detail(id,model);
        }
    }
}
