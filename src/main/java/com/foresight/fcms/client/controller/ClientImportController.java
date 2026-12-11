package com.foresight.fcms.client.controller;

import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.foresight.fcms.shared.controller.ResourceFeedback;
import com.foresight.fcms.client.saccos.dto.*;
import com.foresight.fcms.client.service.ClientImportService;
import com.foresight.fcms.shared.dto.RegisterQuery;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.MessageSource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@Controller
@RequestMapping("/clients/{category:saccos|amcos|unions|microfinance|others|type-[0-9]+}/import")
@org.springframework.security.access.prepost.PreAuthorize("hasAuthority('client.import') and hasAuthority('client.read') and hasAuthority('client.write')")
public class ClientImportController {
    private final ClientImportService imports;
    private final MessageSource messages;

    private final com.foresight.fcms.catalog.CatalogService catalog;
    public ClientImportController(ClientImportService imports, MessageSource messages,com.foresight.fcms.catalog.CatalogService catalog) {
        this.catalog=catalog;
        this.imports = imports;
        this.messages = messages;
    }

    @InitBinder("upload")
    public void uploadFields(org.springframework.web.bind.WebDataBinder binder) {
        binder.setAllowedFields("requestKey","file");
    }

    @ModelAttribute
    public void base(@PathVariable String category,Model model) {
        model.addAttribute("breadcrumbUrl", "/clients/"+category);
        model.addAttribute("breadcrumbCategoryUrl","/catalog/client-types");
        model.addAttribute("breadcrumbCategoryLabel","catalog.client-types");
        model.addAttribute("breadcrumbParentAllowed",true);
        model.addAttribute("breadcrumbCollection",false);
        model.addAttribute("breadcrumbParentText",catalog.type(category).label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        model.addAttribute("breadcrumbCurrent", "import.title");
        model.addAttribute("resourceKey", category+"-import-preview");
        model.addAttribute("clientRoute","/clients/"+category);model.addAttribute("categoryLabel",categoryLabel(category));
    }

    @GetMapping
    public String upload(@PathVariable String category,Model model) {
        imports.formAccess();
        var form = new SaccosImportUpload();
        form.setRequestKey(UUID.randomUUID());
        model.addAttribute("upload", form);
        return uploadView(category,model);
    }

    private String uploadView(String category,Model model) {
        model.addAttribute("columns", imports.columns(category));
        model.addAttribute("drafts", imports.drafts(category));
        return "clients/import-upload";
    }

    @GetMapping("/template.xlsx")
    public ResponseEntity<byte[]> template(@PathVariable String category) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"fcms-"+category+"-import.xlsx\"")
                .body(imports.template(category));
    }

    @PostMapping
    public String stage(
            @PathVariable String category,
            @ModelAttribute("upload") SaccosImportUpload form,
            BindingResult binding,
            Model model,
            Locale locale,
            HttpServletResponse response, RedirectAttributes redirect) {
        imports.formAccess();
        if (binding.hasErrors())
            model.addAttribute(
                    "formError", messages.getMessage("import.error.request", null, locale));
        else
            try {
                return ResourceFeedback.info(redirect, "/clients/"+category+"/import/"
                        + imports.stage(category,form.getFile(), form.getRequestKey()), "feedback.importPreviewReady");
            } catch (IllegalArgumentException error) {
                model.addAttribute(
                        Set.of(
                                                "import.error.rate",
                                                "import.error.drafts",
                                                "import.error.request",
                                                "error.invalid")
                                        .contains(String.valueOf(error.getMessage()))
                                ? "formError"
                                : "fileError",
                        error(error, locale));
            }
        response.setStatus(422);
        return uploadView(category,model);
    }

    @GetMapping("/{token:[0-9a-fA-F-]{36}}")
    public String preview(
            @PathVariable String category,
            @PathVariable UUID token, @ModelAttribute("query") RegisterQuery query, Model model) {
        var preview = imports.preview(category,token, query);
        model.addAttribute("preview", preview);
        model.addAttribute("records", preview.records());
        model.addAttribute("baseUrl", "/clients/"+category+"/import/" + token);
        model.addAttribute("breadcrumbCurrent", "import.preview");
        return "clients/import-preview";
    }

    @PostMapping("/{token:[0-9a-fA-F-]{36}}/commit")
    public String commit(
            @PathVariable String category,
            @PathVariable UUID token, Model model, Locale locale, HttpServletResponse response, RedirectAttributes redirect) {
        try {
            if (imports.commit(category,token))
                return ResourceFeedback.success(redirect, imports.committedRegister(category,token), "feedback.clientsImported", "/clients/"+category+"/import/" + token);
            model.addAttribute("actionError", messages.getMessage("import.error.expired", null, locale));
            response.setStatus(409);
        } catch (IllegalArgumentException error) {
            model.addAttribute("actionError", error(error, locale));
            response.setStatus(409);
        } catch (DataAccessException error) {
            model.addAttribute(
                    "actionError", messages.getMessage("import.error.commit", null, locale));
            response.setStatus(409);
        }
        return preview(category,token, new RegisterQuery(), model);
    }

    @PostMapping("/{token:[0-9a-fA-F-]{36}}/discard")
    public String discard(@PathVariable String category,@PathVariable UUID token) {
        imports.discard(category,token);
        return "redirect:/clients/"+category+"/import/" + token;
    }

    private String categoryLabel(String category) {if(category.startsWith("type-"))return "catalog.profile";return "client.category."+switch(category){case "microfinance"->"microfinance_clients";case "others"->"other_clients";default->category;};}

    private String error(IllegalArgumentException error, Locale locale) {
        String code = error.getMessage();
        if (code == null
                || !(code.startsWith("import.error.")
                        || Set.of(
                                        "error.invalid",
                                        "error.uploadBusy",
                                        "error.uploadRejected",
                                        "error.uploadUnavailable")
                                .contains(code))) code = "error.invalid";
        Object[] args =
                error instanceof SaccosImportFailure failure
                        ? new Object[] {failure.line(), failure.field()}
                        : new Object[0];
        return messages.getMessage(
                code, args, messages.getMessage("error.invalid", null, locale), locale);
    }
}
