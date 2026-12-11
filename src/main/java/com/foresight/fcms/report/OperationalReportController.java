package com.foresight.fcms.report;

import com.foresight.fcms.finance.ledger.model.LedgerKind;
import com.foresight.fcms.finance.ledger.dto.LedgerQuery;
import com.foresight.fcms.report.service.LedgerReportPdfService;
import com.foresight.fcms.report.service.OperationalReportPdfService;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.workforce.dto.WorkQuery;
import com.foresight.fcms.workforce.model.WorkKind;

import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

@Controller
public class OperationalReportController {
    private final OperationalReportPdfService pdf;
    private final LedgerReportPdfService ledgerPdf;
    private final com.foresight.fcms.accounting.service.PettyCashService pettyCash;

    public OperationalReportController(
            OperationalReportPdfService pdf, LedgerReportPdfService ledgerPdf,
            com.foresight.fcms.accounting.service.PettyCashService pettyCash) {
        this.pdf = pdf;
        this.ledgerPdf = ledgerPdf;
        this.pettyCash = pettyCash;
    }

    @GetMapping("/finance/{ledger:petty-cash|bulk-sms}/print.pdf")
    public ResponseEntity<byte[]> ledger(
            @PathVariable String ledger, @ModelAttribute LedgerQuery query, Locale locale,
            jakarta.servlet.http.HttpServletRequest request) {
        if (ledger.equals("petty-cash")) {
            var account = pettyCash.account().orElseThrow(() -> new IllegalArgumentException("petty.accountUnavailable"));
            var uri = org.springframework.web.util.UriComponentsBuilder.fromPath(request.getContextPath()
                    + "/accounting/accounts/" + account.id() + "/ledger/print.pdf");
            if (query.getFrom()!=null) uri.queryParam("from",query.getFrom());
            if (query.getTo()!=null) uri.queryParam("to",query.getTo());
            return ResponseEntity.status(HttpStatus.FOUND).cacheControl(CacheControl.noStore()).location(uri.build().toUri()).build();
        }
        return output(ledger, ledgerPdf.render(LedgerKind.from(ledger), query, locale));
    }

    @GetMapping("/{workspace:tasks|leaves|staff-reports}/print.pdf")
    public ResponseEntity<byte[]> work(
            @PathVariable String workspace, @ModelAttribute WorkQuery query, Locale locale) {
        return output(workspace, pdf.work(WorkKind.from(workspace), query, locale));
    }

    @GetMapping("/finance/{ledger:petty-cash|bulk-sms}/{id}/print.pdf")
    public ResponseEntity<byte[]> receipt(
            @PathVariable String ledger, @PathVariable long id, Locale locale) {
        return output(ledger + "-" + id, pdf.receipt(LedgerKind.from(ledger), id, locale));
    }

    private ResponseEntity<byte[]> output(String name, byte[] body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=" + name + ".pdf")
                .body(body);
    }
}
