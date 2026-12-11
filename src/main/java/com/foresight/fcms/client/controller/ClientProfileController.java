package com.foresight.fcms.client.controller;

import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.accounting.service.AccountingDocumentPdfService;
import com.foresight.fcms.client.dto.ClientProfileForm;
import com.foresight.fcms.client.dto.ClientRegisterQuery;
import com.foresight.fcms.client.service.ClientProfileService;
import com.foresight.fcms.client.view.ClientRegisterExport;
import com.foresight.fcms.shared.controller.FormErrors;
import com.foresight.fcms.shared.controller.ResourceFeedback;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/clients/{slug:[a-z0-9-]+}")
public class ClientProfileController {
    private final com.foresight.fcms.catalog.CatalogService catalog;
    private final com.foresight.fcms.client.service.ClientContractService contracts;
    private final ClientProfileService profiles;
    private final AccessService access;
    private final ClientRegisterExport exports;
    private final AccountingDocumentPdfService pdf;

    public ClientProfileController(ClientProfileService profiles, AccessService access,
            ClientRegisterExport exports, AccountingDocumentPdfService pdf, com.foresight.fcms.catalog.CatalogService catalog,com.foresight.fcms.client.service.ClientContractService contracts) {
        this.contracts=contracts;
        this.catalog=catalog;
        this.profiles = profiles;
        this.access = access;
        this.exports = exports;
        this.pdf = pdf;
    }

    @ModelAttribute
    void clientBreadcrumb(@PathVariable String slug,HttpServletRequest request,Model model) {
        var definition=catalog.type(slug);
        String label=definition.label(org.springframework.context.i18n.LocaleContextHolder.getLocale());
        String route="/clients/"+definition.slug();
        boolean collection=request.getServletPath().equals(route) && request.getMethod().equals("GET");
        model.addAttribute("breadcrumbCategoryUrl","/catalog/client-types");
        model.addAttribute("breadcrumbCategoryLabel","catalog.client-types");
        model.addAttribute("breadcrumbUrl",route);
        model.addAttribute("breadcrumbParentAllowed",true);
        model.addAttribute("breadcrumbCollection",collection);
        model.addAttribute("breadcrumbLabel","catalog.client-types");
        model.addAttribute("breadcrumbParentText",label);
        model.addAttribute("breadcrumbCurrentText",collection?label:null);
        model.addAttribute("breadcrumbCurrent","common.create");
    }

    @InitBinder("profileForm")
    void profileFields(WebDataBinder binder) {
        binder.setAllowedFields("name", "entryDate", "region", "memberCount", "contactName",
                "contactPhone", "contactEmail", "contractStatus", "operationalStatus", "version","revision","values[*]");
    }

    @GetMapping
    public String register(@PathVariable String slug, @ModelAttribute("query") ClientRegisterQuery query,
            @RequestParam(required = false) Long financialYearId,
            @RequestParam(required = false) Long paymentStatusId, Model model) {
        var definition=catalog.type(slug);
        model.addAttribute("fields",catalog.fields(definition.id(),"CLIENT",definition.revision()));
        model.addAttribute("definitionId",definition.id());
        model.addAttribute("typeLabel",definition.label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        model.addAttribute("records", profiles.list(slug, query, financialYearId, paymentStatusId));
        model.addAttribute("financialYearId", financialYearId);
        model.addAttribute("paymentStatusId", paymentStatusId);
        model.addAttribute("profileCategory", profiles.resolve(slug));
        return "clients/profile-register";
    }

    @GetMapping("/print")
    @PreAuthorize("hasAuthority('client.export')")
    public String print(@PathVariable String slug, @ModelAttribute ClientRegisterQuery query,
            @RequestParam(required = false) Long financialYearId,
            @RequestParam(required = false) Long paymentStatusId, java.util.Locale locale,
            Model model, HttpServletResponse response) {
        var document = exports.statement(profiles.resolve(slug),
                profiles.export(slug, query, financialYearId, paymentStatusId), locale);
        model.addAttribute("statementDocument", document);
        return printView(model, response);
    }

    @ExceptionHandler(ClientProfileService.ExportLimitExceeded.class)
    public String exportLimit(HttpServletRequest request, HttpServletResponse response, Model model) {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        model.addAttribute("errorCode", "error.clientExportLimit");
        return request.getRequestURI().endsWith("/print") ? printView(model, response) : "shared/error";
    }

    private String printView(Model model, HttpServletResponse response) {
        model.addAttribute("clientRegisterPrint", true);
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setHeader("X-Frame-Options", "SAMEORIGIN");
        return "accounting/statement-print";
    }

    @GetMapping("/print.pdf")
    @PreAuthorize("hasAuthority('client.export')")
    public ResponseEntity<byte[]> exportPdf(@PathVariable String slug, @ModelAttribute ClientRegisterQuery query,
            @RequestParam(required = false) Long financialYearId,
            @RequestParam(required = false) Long paymentStatusId, java.util.Locale locale) {
        var document = exports.statement(profiles.resolve(slug),
                profiles.export(slug, query, financialYearId, paymentStatusId), locale);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + slug + ".pdf")
                .body(pdf.statement(document, locale));
    }

    @GetMapping("/export.xlsx")
    @PreAuthorize("hasAuthority('client.export')")
    public ResponseEntity<byte[]> excel(@PathVariable String slug, @ModelAttribute ClientRegisterQuery query,
            @RequestParam(required = false) Long financialYearId,
            @RequestParam(required = false) Long paymentStatusId, java.util.Locale locale) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + slug + ".xlsx")
                .body(exports.excel(profiles.export(slug, query, financialYearId, paymentStatusId),locale,profiles.profileFields(slug)));
    }

    @GetMapping({"/{id:[0-9]+}/contract","/{id:[0-9]+}/profile/contract"})
    public ResponseEntity<org.springframework.core.io.Resource> contract(@PathVariable String slug,@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=contract.pdf").body(contracts.download(slug,id));
    }
    @GetMapping({"/{id:[0-9]+}","/{id:[0-9]+}/profile"})
    public String configuredDetail(@PathVariable String slug,@PathVariable long id,Model model) {
        var type=catalog.type(slug);
        var profile=profiles.find(slug,id);model.addAttribute("profile",profile);
        model.addAttribute("breadcrumbCurrentText",profile.name());
        model.addAttribute("type",type);
        model.addAttribute("fields",profiles.recordedFields(slug,id));
        model.addAttribute("values",profile.values());
        return "catalog/client-detail";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('client.write')")
    public String create(@PathVariable String slug, Model model) {
        var form = new ClientProfileForm();
        form.setEntryDate(com.foresight.fcms.shared.time.ApplicationCalendar.today());
        model.addAttribute("profileForm", form);
        return form(slug, null, model);
    }

    @GetMapping("/{id:[0-9]+}/edit")
    @PreAuthorize("hasAuthority('client.write')")
    public String edit(@PathVariable String slug, @PathVariable long id, Model model) {
        var profile = profiles.find(slug, id);
        var form = new ClientProfileForm();
        form.setName(profile.name());
        form.setEntryDate(profile.entryDate());
        form.setRegion(profile.region());
        form.setMemberCount(profile.memberCount());
        form.setContactName(profile.contactName());
        form.setContactPhone(profile.phone());
        form.setContactEmail(profile.email());
        form.setContractStatus(profile.contractStatus());
        form.setOperationalStatus(profile.operationalStatus());
        form.setVersion(profile.version());
        form.setValues(profiles.attributes(slug,id));
        model.addAttribute("profileForm", form);
        model.addAttribute("entryDateOptional", profile.entryDate() == null);
        return form(slug, id, model);
    }

    @PostMapping({"", "/{id:[0-9]+}"})
    @PreAuthorize("hasAuthority('client.write')")
    public String save(@PathVariable String slug, @PathVariable(required = false) Long id,
            @Valid @ModelAttribute("profileForm") ClientProfileForm profileForm, BindingResult errors,
            @RequestParam(required = false) MultipartFile contractUpload, HttpServletRequest request,
            Model model, RedirectAttributes redirect) {
        // Spring MVC also supplies URI variables and request headers to the binder.
        var transport = java.util.Set.of("_csrf", "_method", "contractUpload", "submit", "lang");
        if (java.util.Arrays.stream(errors.getSuppressedFields()).anyMatch(field ->
                request.getParameterMap().containsKey(field) && !transport.contains(field)))
            errors.reject("error.invalid");
        var category = profiles.resolve(slug);
        if (!errors.hasErrors()) {
            try {
                var saved = profiles.save(slug, id, profileForm, id == null ? contractUpload : null);
                String detail = category.route() + "/" + saved.id();
                if (id != null) return ResourceFeedback.success(redirect, detail, "feedback.saved", null);
                var actor = access.current();
                if (!slug.equals("others") && actor.has("workspace.accounting") && actor.has("accounting.read") && actor.has("accounting.write"))
                    redirect.addFlashAttribute("setupFeesUrl", "/accounting/vouchers/journals/new?clientKey=" + slug + ":" + saved.id());
                String destination = category.route();
                if (saved.financialYearId() != null) destination += "?financialYearId=" + saved.financialYearId();
                return ResourceFeedback.success(redirect, destination, "feedback.clientCreated", detail);
            } catch (OptimisticLockingFailureException failure) {
                errors.reject("error.stale");
            } catch (IllegalArgumentException failure) {
                if (java.util.Set.of("error.uploadBusy", "error.uploadRejected", "error.uploadUnavailable").contains(failure.getMessage()))
                    model.addAttribute("contractError", failure.getMessage());
                else FormErrors.reject(errors, failure, "error.invalid");
            } catch (org.springframework.dao.DataAccessException failure) {
                FormErrors.conflict(errors, failure, java.util.Map.of());
            }
        }
        return form(slug, id, model);
    }

    private String form(String slug, Long id, Model model) {
        var category = profiles.resolve(slug);
        var type=catalog.type(slug);
        var profileForm=(ClientProfileForm)model.getAttribute("profileForm");
        if(profileForm.getRevision()==0) profileForm.setRevision(type.revision());
        model.addAttribute("fields",catalog.fields(type.id(),"CLIENT",type.revision()));
        model.addAttribute("profileCategory", category);
        model.addAttribute("clientId", id);
        model.addAttribute("formAction", category.route() + (id == null ? "" : "/" + id));
        if (id != null) {
            model.addAttribute("breadcrumbCurrent","common.edit");
            model.addAttribute("breadcrumbRecordUrl",category.route()+"/"+id);
            model.addAttribute("breadcrumbRecordName",profileForm.getName());
            model.addAttribute("clientNumber", category.number(id));
            if (slug.equals("saccos") && !model.containsAttribute("entryDateOptional"))
                model.addAttribute("entryDateOptional", profiles.find(slug, id).entryDate() == null);
        }
        return "clients/profile-form";
    }
}
