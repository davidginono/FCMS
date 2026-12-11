package com.foresight.fcms.client.saccos.controller;

import com.foresight.fcms.client.saccos.dto.SaccosFilter;
import com.foresight.fcms.client.saccos.model.SaccosReportType;
import com.foresight.fcms.client.saccos.service.SaccosPdfService;
import com.foresight.fcms.client.saccos.service.SaccosService;

import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/clients")
public class SaccosController {

    private final SaccosService saccosService;
    private final SaccosPdfService pdfService;

    public SaccosController(SaccosService saccosService, SaccosPdfService pdfService) {
        this.saccosService = saccosService;
        this.pdfService = pdfService;

    }

    @GetMapping("/saccos/paid")
    public String paidSaccos(
            @ModelAttribute("filter") SaccosFilter filter, RedirectAttributes redirectAttributes) {
        addFilterRedirectAttributes(filter, redirectAttributes);
        redirectAttributes.addAttribute("paymentStatusId", 1L);
        return "redirect:/clients/saccos";
    }

    @GetMapping("/saccos/unpaid")
    public String unpaidSaccos(
            @ModelAttribute("filter") SaccosFilter filter, RedirectAttributes redirectAttributes) {
        addFilterRedirectAttributes(filter, redirectAttributes);
        redirectAttributes.addAttribute("paymentStatusId", 2L);
        return "redirect:/clients/saccos";
    }

    @GetMapping("/saccos/paid/print.pdf")
    @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('client.export')")
    public ResponseEntity<byte[]> printPaidSaccosPdf(
            @ModelAttribute("filter") SaccosFilter filter) {
        filter.setPaymentStatusId(1L);
        var export = saccosService.exportSaccosWithTotals(filter);
        byte[] pdf =
                pdfService.paymentSummaryPdf(
                        "Paid SACCOS - " + export.selectedFinancialYearLabel(),
                        export.rows(),
                        export.totals(),
                        true);
        return pdf("paid-saccos.pdf", pdf);
    }

    @GetMapping("/saccos/unpaid/print.pdf")
    @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('client.export')")
    public ResponseEntity<byte[]> printUnpaidSaccosPdf(
            @ModelAttribute("filter") SaccosFilter filter) {
        filter.setPaymentStatusId(2L);
        var export = saccosService.exportSaccosWithTotals(filter);
        byte[] pdf =
                pdfService.paymentSummaryPdf(
                        "Unpaid SACCOS", export.rows(), export.totals(), false);
        return pdf("unpaid-saccos.pdf", pdf);
    }

    @PostMapping("/saccos/search")
    public String searchSaccos(
            @RequestParam(name = "search", required = false) String search,
            RedirectAttributes redirectAttributes) {
        redirectAttributes.addAttribute("search", search == null ? "" : search.trim());
        return "redirect:/clients/saccos";
    }

    private void populateOptions(Model model) {
        model.addAttribute("financialYears", saccosService.financialYears());
        model.addAttribute("paymentStatuses", saccosService.paymentStatuses());
        model.addAttribute("reportTypes", saccosService.reportTypes());
    }

    private void addFilterRedirectAttributes(
            SaccosFilter filter, RedirectAttributes redirectAttributes) {
        if (filter.getFinancialYearId() != null) {
            redirectAttributes.addAttribute("financialYearId", filter.getFinancialYearId());
        }
        if (filter.getSearch() != null && !filter.getSearch().isBlank()) {
            redirectAttributes.addAttribute("search", filter.getSearch().trim());
        }
    }

    private ResponseEntity<byte[]> pdf(String filename, byte[] bytes) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\"")
                .body(bytes);
    }
}
