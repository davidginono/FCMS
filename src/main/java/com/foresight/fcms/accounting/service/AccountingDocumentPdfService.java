package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.StatementDocument;
import com.foresight.fcms.accounting.view.AccountingStationery;
import com.foresight.fcms.shared.view.InvoiceDocument;
import com.foresight.fcms.shared.view.ApplicationTimestamps;
import com.lowagie.text.*;
import com.lowagie.text.pdf.*;

import org.springframework.context.MessageSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;

/**
 * Original Microfinance accounting stationery adapted to FCMS and the installed OpenPDF renderer.
 */
@Service
public class AccountingDocumentPdfService {
    private final MessageSource messages;
    private final Semaphore renders = new Semaphore(2);

    public AccountingDocumentPdfService(MessageSource messages) {
        this.messages = messages;
    }

    private String text(String key, Locale locale) {
        return messages.getMessage(key, null, locale);
    }

    private String money(BigDecimal amount, Locale locale) {
        var format = NumberFormat.getNumberInstance(locale);
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return format.format(amount);
    }

    interface Content {
        void write(Document document, PdfWriter writer, BaseFont font) throws Exception;
    }

    private byte[] render(String title, boolean landscape, Content content) {
        if (!renders.tryAcquire()) throw new IllegalArgumentException("error.exportBusy");
        try (var fontBytes =
                        new ClassPathResource("report-fonts/NotoSans-Regular.ttf")
                                .getInputStream();
                var out = new ByteArrayOutputStream()) {
            var face =
                    BaseFont.createFont(
                            "NotoSans-Regular.ttf",
                            BaseFont.IDENTITY_H,
                            BaseFont.EMBEDDED,
                            false,
                            fontBytes.readAllBytes(),
                            null);
            var paper = new Rectangle(595.27563f, 841.8898f);
            var document =
                    new Document(
                            landscape ? new Rectangle(paper.getHeight(), paper.getWidth()) : paper,
                            24,
                            24,
                            28,
                            40);
            var writer = PdfWriter.getInstance(document, out);
            document.addTitle(title);
            document.addCreator("FCMS");
            document.open();
            content.write(document, writer, face);
            document.close();
            return exactPaper(out.toByteArray(), document.getPageSize());
        } catch (Exception e) {
            throw new IllegalStateException("Accounting document generation failed", e);
        } finally {
            renders.release();
        }
    }

    /** Retain the original A4 media box without changing OpenPDF's global number formatting. */
    private byte[] exactPaper(byte[] content, Rectangle size) throws IOException, DocumentException {
        try (var reader = new PdfReader(content);
                var out = new ByteArrayOutputStream()) {
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                var box = new PdfArray();
                for (float value : new float[] {0, 0, size.getWidth(), size.getHeight()})
                    box.add(new PdfNumber(Float.toString(value)));
                reader.getPageN(page).put(PdfName.MEDIABOX, box);
            }
            try (var stamper = new PdfStamper(reader, out)) {
                // Closing writes the existing content with the precise page dictionary.
            }
            return out.toByteArray();
        }
    }

    public byte[] voucher(JournalDocumentService.VoucherDocument source, Locale locale) {
        if (!renders.tryAcquire()) throw new IllegalArgumentException("error.exportBusy");
        try {
            return InvoiceDocument.render(stationery(source, locale));
        } finally {
            renders.release();
        }
    }

    private void note(List<String> notes, String key, String value, Locale locale) {
        if (value != null && !value.isBlank()) notes.add(text(key, locale) + ": " + value);
    }

    private InvoiceDocument.Item posting(String description, String account, boolean debit,
            java.math.BigDecimal amount, Locale locale) {
        return new InvoiceDocument.Item(
                description + "\n" + text(debit ? "gl.debit" : "gl.credit", locale) + ": " + account,
                money(amount, locale));
    }

    private InvoiceDocument.Source stationery(
            JournalDocumentService.VoucherDocument source, Locale locale) {
        var j = source.journal();
        boolean receipt = j.kind().equals("RECEIPT");
        var items = new ArrayList<InvoiceDocument.Item>();
        if (source.header() != null) {
            for (var transaction : source.transactions()) {
                String description = transaction.description();
                if (!transaction.activityName().isBlank()) description += "\n" + transaction.activityName();
                if (!transaction.transactionName().isBlank()) description += "\n" + transaction.transactionName();
                if (!transaction.component().equals("TOTAL"))
                    description += "\n" + text("voucher.component." + transaction.component(), locale);
                if (receipt) {
                    items.add(new InvoiceDocument.Item(description, money(transaction.amount(), locale)));
                } else {
                    for (var entry : transaction.postings().stream()
                            .sorted(java.util.Comparator.comparingInt(e -> e.side().equals("CREDIT") ? 0 : 1)).toList())
                        items.add(posting(description, entry.account().name(), entry.side().equals("DEBIT"),
                                entry.amount(), locale));
                }
            }
        } else if (receipt) {
            for (var item : source.receiptItems())
                items.add(new InvoiceDocument.Item(item.particulars(), money(item.amount(), locale)));
        } else {
            for (var line : j.lines()) {
                boolean debit = line.debit().signum() != 0;
                items.add(posting(line.description(), line.accountCode() + " - " + line.accountName(), debit,
                        debit ? line.debit() : line.credit(), locale));
            }
        }
        String narration =
                j.description()
                        + "\n"
                        + text("gl.evidence", locale)
                        + ": "
                        + j.evidenceReference()
                        + "\n"
                        + text("gl.cashFlowClassification", locale)
                        + ": "
                        + text("gl.flow." + j.cashFlow(), locale);
        if(source.equity()!=null) {
            var movement=source.equity();
            String label=movement.name()==null || movement.name().isBlank()?text("gl.equity.movement."+movement.category(),locale):locale.getLanguage().equals("sw") && movement.nameSw()!=null && !movement.nameSw().isBlank()?movement.nameSw():movement.name();
            narration+="\n"+text("equity.movementType",locale)+": "+label;
        }
        if (!j.reviewComment().isBlank())
            narration += "\n" + text("gl.review", locale) + ": " + j.reviewComment();
        if (j.reversesId() != null)
            narration += "\n" + text("ledger.reversalOf", locale) + ": #" + j.reversesId();
        if (j.reversedBy() != null)
            narration += "\n" + text("ledger.reversedBy", locale) + ": #" + j.reversedBy();
        String status = text("status." + j.state(), locale);
        String amount = money(source.amount(), locale);
        var notes = new ArrayList<String>();
        note(notes, "common.status", status, locale);
        note(notes, "common.reference", j.reference(), locale);
        String party = source.header() == null ? "" : source.header().party();
        if (source.header() != null) note(notes, "common.client", source.header().clientName(), locale);
        note(notes, "gl.document.moneyAccount", String.join("\n", source.moneyAccounts()), locale);
        if (!receipt) {
            note(notes, "gl.document.totalDebit", money(j.total(), locale), locale);
            note(notes, "gl.document.totalCredit", money(j.total(), locale), locale);
        }
        note(notes, "gl.document.totalAmount", amount, locale);
        note(notes, "gl.document.amountWords", source.words(), locale);
        note(notes, "gl.document.narration", narration, locale);
        note(notes, "gl.maker", j.maker() + " (#" + j.makerId() + ")", locale);
        if (j.checkerId() != null) note(notes, "gl.checker", j.checker() + " (#" + j.checkerId() + ")", locale);
        note(notes, "gl.document.postedAt", timestamp(source.postedAt()), locale);
        return new InvoiceDocument.Source(
                text("gl.kind." + j.kind(), locale), text("gl.voucherId", locale),
                source.header() == null ? "#" + j.id() : source.header().number(),
                party, "", "", "", j.date(), "", null, "", false, "TZS", items, amount,
                "FCMS  |  " + status, text("gl.document.page", locale),
                text("gl.document.postingRecord", locale), String.join("\n", notes));
    }

    private String timestamp(java.time.Instant instant) {
        return instant == null
                ? ""
                : java.time.format.DateTimeFormatter.ofPattern(
                                "dd/MM/uuuu HH:mm:ss z", Locale.ENGLISH)
                        .withZone(java.time.ZoneId.of("Africa/Dar_es_Salaam"))
                        .format(instant);
    }

    public byte[] statement(StatementDocument source, Locale locale) {
        return statementPages(List.of(source),locale);
    }

    public byte[] statementPages(List<StatementDocument> sections,Locale locale) {
        var source=sections.getFirst();
        return render(
                source.title(),
                source.landscape(),
                (document, writer, face) -> {
                    var page =
                            new AccountingStationery(
                                    document,
                                    writer,
                                    face,
                                    source.style().equals("equity")?source.title():source.title().toUpperCase(locale),
                                    source.context(),
                                    AccountingStationery.Style.valueOf(
                                            source.style().toUpperCase(Locale.ROOT)));
                    boolean first=true;
                    for(var section:sections) {
                        if(!first) page.continueTable();
                        first=false;
                        var columns=section.columns();
                        float[] weights=new float[columns.size()];
                        boolean[] numeric=new boolean[columns.size()];
                        for(int i=0;i<columns.size();i++) {
                            weights[i]=columns.get(i).weight();
                            numeric[i]=columns.get(i).numeric();
                        }
                        if(section.grouped()) page.columnGroups(
                                columns.stream().map(StatementDocument.Column::group).toList(),
                                columns.stream().mapToInt(StatementDocument.Column::span).toArray());
                        page.columns(columns.stream().map(StatementDocument.Column::label).toList(),weights,numeric);
                        for(var row:section.rows())
                            if(row.heading()) page.section(row.label());
                            else page.row(row.cells(),row.total());
                        page.endTable();
                        if(section.style().equals("equity"))page.text(section.context().get(1));
                        page.text(section.notice());
                    }
                    if (!source.provenance().isEmpty()) {
                        page.appendix(text("gl.reportStatus", locale));
                        for (String value : source.provenance()) page.text(value);
                    }
                });
    }
}
