package com.foresight.fcms.sales.service;

import com.foresight.fcms.sales.dto.SalesDocument;
import com.foresight.fcms.shared.view.InvoiceDocument;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;

/** Maps sales documents onto the approved FCMS invoice stationery. */
@Service
public class SalesPdfService {
    private final Semaphore renders = new Semaphore(2);

    public byte[] render(SalesDocument source) {
        if (!renders.tryAcquire()) throw new IllegalArgumentException("error.exportBusy");
        try {
            var data = source.data();
            boolean proforma = source.kind().equals("PROSPECT");
            var money = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ENGLISH));
            var items = data.getItems().stream()
                    .map(item -> new InvoiceDocument.Item(item.getDescription(), money(item.getAmount(), money)))
                    .toList();
            return InvoiceDocument.render(new InvoiceDocument.Source(
                    proforma ? "Proforma Invoice" : "Invoice", proforma ? "Proforma No." : "Invoice No.",
                    data.getDocumentNumber(), data.getClientName(), data.getBillingAddress(),
                    data.getBillingCity().isEmpty() ? data.getRegion() : data.getBillingCity(), data.getBillingTin(),
                    data.getDocumentDate(), proforma ? "Valid until" : "Due date", data.getValidUntil(),
                    data.getPaymentMethod(), true, data.getCurrency(), items, money(source.amount(), money),
                    proforma ? "Proforma only - not a tax invoice or receipt." : "", "", "Terms and notes", data.getTerms()));
        } finally {
            renders.release();
        }
    }

    private static String money(BigDecimal amount, DecimalFormat format) {
        format.setMinimumFractionDigits(amount.remainder(BigDecimal.ONE).signum() == 0 ? 0 : 2);
        return format.format(amount);
    }
}
