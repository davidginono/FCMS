package com.foresight.fcms.report.controller;

import com.foresight.fcms.accounting.service.AccountingDocumentPdfService;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.report.service.ServiceCollectionReport.Query;
import com.foresight.fcms.report.service.ServiceCollectionReport;
import com.foresight.fcms.report.service.ServiceReportPresentation;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.util.Locale;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping("/reports/services")
@PreAuthorize("hasAuthority('accounting.report') and hasAuthority('client.read')")
public class ServiceCollectionReportController {
    private final ServiceCollectionReport reports;
    private final ServiceReportPresentation presentation;
    private final AccountingDocumentPdfService pdf;

    public ServiceCollectionReportController(ServiceCollectionReport reports,ServiceReportPresentation presentation,
                                             AccountingDocumentPdfService pdf) {
        this.reports=reports; this.presentation=presentation; this.pdf=pdf;
    }

    @ModelAttribute("filter")
    Query filter(@RequestParam(required=false) Long serviceId,@RequestParam(required=false) LocalDate asOf,
                 @RequestParam(defaultValue="") String type,@RequestParam(defaultValue="") String region,
                 @RequestParam(defaultValue="") String status,@RequestParam(defaultValue="") String clientKey,
                 @RequestParam(defaultValue="0") int page,HttpServletRequest req,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        for(String obsolete:java.util.List.of("apply","group","from","to","financialFieldId"))
            if(req.getParameter(obsolete)!=null) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND);
        if(serviceId==null) {
            if(!req.getRequestURI().endsWith("/reports/services")) throw new IllegalArgumentException("error.invalid");
            return null;
        }
        return new Query(serviceId,asOf,type,region,status,clientKey,page);
    }

    @GetMapping
    String list(@ModelAttribute("query") RegisterQuery query,Locale locale,Model model) {
        model.addAttribute("records",reports.list(query,locale));
        var filter=(Query)model.getAttribute("filter");
        if(filter!=null) model.addAttribute("options",reports.options(filter,locale));
        return "catalog/report";
    }

    @GetMapping("/options/{kind:client|region}")
    @ResponseBody
    public Object choices(@RequestParam long serviceId,@PathVariable String kind,
                          @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page) {
        return reports.choices(serviceId,kind,search,page);
    }

    @GetMapping("/preview")
    String preview(@ModelAttribute("filter") Query q,Locale locale,Model model,HttpServletRequest req) {
        var result=reports.run(q,locale,false);
        model.addAttribute("statementDocument",presentation.document(result,locale,req.getContextPath()));
        model.addAttribute("statementEmpty",result.rows().isEmpty());
        model.addAttribute("hasNext",result.next());
        model.addAttribute("breadcrumbCurrentText",result.serviceLabel());
        return "catalog/report-preview";
    }

    @GetMapping("/movements")
    @PreAuthorize("hasAuthority('accounting.report') and hasAuthority('client.read') and hasAuthority('accounting.read')")
    String movements(@ModelAttribute("filter") Query q,@RequestParam(required=false) Long fieldId,Locale locale,Model model) {
        var rows=reports.movements(q,fieldId,locale);
        model.addAttribute("movements",rows.subList(0,Math.min(50,rows.size())));
        model.addAttribute("fieldId",fieldId);
        model.addAttribute("hasNext",rows.size()>50);
        return "catalog/report-movements";
    }

    @GetMapping("/print")
    @PreAuthorize("hasAuthority('accounting.report') and hasAuthority('client.read') and hasAuthority('client.export')")
    String print(@ModelAttribute("filter") Query q,Locale locale,Model model,HttpServletResponse response) {
        var pages=presentation.pages(reports.run(q,locale,true),locale);
        model.addAttribute("statementDocument",pages.getFirst());
        model.addAttribute("statementPages",pages);
        model.addAttribute("clientRegisterPrint",true);
        response.setHeader("X-Frame-Options","SAMEORIGIN");
        return "accounting/statement-print";
    }

    @GetMapping({"/print.pdf","/export.xlsx"})
    @PreAuthorize("hasAuthority('accounting.report') and hasAuthority('client.read') and hasAuthority('client.export')")
    ResponseEntity<byte[]> download(@ModelAttribute("filter") Query q,Locale locale,HttpServletRequest req) {
        boolean excel=req.getRequestURI().endsWith(".xlsx");
        var pages=presentation.pages(reports.run(q,locale,true),locale);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=service-report."+(excel?"xlsx":"pdf")).contentType(excel
                ?MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"):MediaType.APPLICATION_PDF)
                .body(excel?presentation.excel(pages):pdf.statementPages(pages,locale));
    }

    @ExceptionHandler(ServiceCollectionReport.SetupRequired.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    String incomplete(Model model) {
        model.addAttribute("errorCode","catalog.setupRequired");return "shared/error";
    }
    @ExceptionHandler(ServiceCollectionReport.RequestLimitExceeded.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    String busy(Model m,HttpServletResponse response) {
        response.setHeader("Retry-After","900");m.addAttribute("errorCode","error.exportBusy");return "shared/error";
    }
    @ExceptionHandler(com.foresight.fcms.client.service.ClientProfileService.ExportLimitExceeded.class)
    String limit(Model m,HttpServletResponse response) {
        response.setStatus(400);m.addAttribute("errorCode","error.clientExportLimit");return "shared/error";
    }
}
