package com.foresight.fcms.client.controller;

import com.foresight.fcms.client.dto.ClientContractForm;
import com.foresight.fcms.client.service.ClientContractService;
import com.foresight.fcms.shared.controller.FormErrors;
import com.foresight.fcms.shared.controller.ResourceFeedback;

import jakarta.validation.Valid;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/clients/{slug:[a-z0-9-]+}/{id:[0-9]+}")
@PreAuthorize("hasAuthority('client.read') and hasAuthority('client.write')")
public class ClientContractController {
    private final ClientContractService clients;

    private final com.foresight.fcms.catalog.CatalogService catalog;

    public ClientContractController(ClientContractService clients, com.foresight.fcms.catalog.CatalogService catalog) {
        this.catalog=catalog;
        this.clients = clients;
    }

    private ClientContractService.ClientContract context(String slug, long id, Model model) {
        var record = clients.find(slug, id);
        model.addAttribute("record", record);
        model.addAttribute("clientRoute", "/clients/" + slug);
        model.addAttribute("breadcrumbCategoryUrl","/catalog/client-types");
        model.addAttribute("breadcrumbCategoryLabel","catalog.client-types");
        model.addAttribute("breadcrumbUrl","/clients/"+slug);
        model.addAttribute("breadcrumbParentAllowed",true);
        model.addAttribute("breadcrumbCollection",false);
        model.addAttribute("breadcrumbParentText",catalog.type(slug).label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        model.addAttribute("breadcrumbCurrent","client.updateContract");model.addAttribute("breadcrumbRecordUrl","/clients/"+slug+"/"+id);model.addAttribute("breadcrumbRecordName",record.name());
        return record;
    }

    @GetMapping("/contract/edit")
    public String contract(@PathVariable String slug, @PathVariable long id, Model model) {
        var record = context(slug, id, model);
        if (!model.containsAttribute("form")) {
            var form = new ClientContractForm();
            form.setVersion(record.version());
            model.addAttribute("form", form);
        }
        return "clients/client-contract-form";
    }

    @PostMapping("/contract")
    public String saveContract(
            @PathVariable String slug,
            @PathVariable long id,
            @Valid @ModelAttribute("form") ClientContractForm form,
            BindingResult errors,
            Model model,
            RedirectAttributes redirect) {
        if (!errors.hasErrors())
            try {
                clients.updateContract(slug, id, form.getVersion(), form.getContractUpload());
                return ResourceFeedback.success(
                        redirect, "/clients/" + slug + "/" + id, "feedback.contractUpdated", null);
            } catch (OptimisticLockingFailureException e) {
                errors.reject("error.stale");
            } catch (IllegalArgumentException e) {
                if (e instanceof com.foresight.fcms.shared.validation.FieldValidationException)
                    FormErrors.reject(errors, e, "error.invalid");
                else
                    errors.rejectValue(
                            "contractUpload",
                            java.util.Set.of(
                                                    "error.uploadBusy",
                                                    "error.uploadRejected",
                                                    "error.uploadUnavailable")
                                            .contains(e.getMessage())
                                    ? e.getMessage()
                                    : "error.invalid");
            }
        return contract(slug, id, model);
    }
}
