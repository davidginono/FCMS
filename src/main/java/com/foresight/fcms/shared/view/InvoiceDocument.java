package com.foresight.fcms.shared.view;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import java.awt.Color;
import java.io.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/** The approved FCMS invoice body, including item continuation and closing artwork. */
public final class InvoiceDocument extends InvoiceStationery {
    public record Item(String description, String amount) {}

    public record Source(
            String title, String numberLabel, String number, String name, String address,
            String city, String taxNumber, LocalDate date, String deadlineLabel, LocalDate deadline,
            String paymentMethod, boolean invoicePaymentInstructions, String currency, List<Item> items, String amount,
            String footerNote, String pageLabel, String notesTitle, String notes) {}

    private final Source source;
    private final Image stamp;
    private final List<PdfTemplate> pageNumbers = new ArrayList<>();
    private float tableBottom;
    private boolean itemsStarted;

    private InvoiceDocument(Source source, OutputStream out) throws IOException, DocumentException {
        super(source.title(), source.numberLabel(), source.number(), out);
        this.source = source;
        stamp = source.invoicePaymentInstructions() ? artwork("company-stamp.png") : null;
        if (!source.pageLabel().isEmpty()) {
            writer.setPageEvent(new PdfPageEventHelper() {
                @Override
                public void onCloseDocument(PdfWriter writer, Document document) {
                    for (int i = 0; i < pageNumbers.size(); i++) {
                        String page = source.pageLabel() + " " + (i + 1) + " / " + pageNumbers.size();
                        var marker = pageNumbers.get(i);
                        marker.beginText();
                        marker.setColorFill(new Color(70, 70, 70));
                        marker.setFontAndSize(face(page, italic), 6.5f);
                        marker.setTextMatrix((65 - width(page, italic, 6.5f)) * MM, 2 * MM);
                        marker.showText(page);
                        marker.endText();
                    }
                }
            });
        }
    }

    public static byte[] render(Source source) {
        try (var output = new ByteArrayOutputStream()) {
            var page = new InvoiceDocument(source, output);
            page.start();
            page.billing();
            page.itemsHeader();
            int number = 0;
            for (var item : source.items()) page.item(++number, item.description(), item.amount());
            page.closing();
            page.finish();
            return output.toByteArray();
        } catch (IOException | DocumentException failure) {
            throw new IllegalStateException("Invoice stationery generation failed", failure);
        }
    }

    @Override
    protected void footer() {
        super.footer();
        if (!source.pageLabel().isEmpty()) {
            var marker = cb.createTemplate(70 * MM, 6 * MM);
            cb.addTemplate(marker, 133 * MM, 8 * MM);
            pageNumbers.add(marker);
        }
    }

    @Override
    protected void continuation() {
        if (itemsStarted) {
            billing();
            itemsHeader();
        }
    }

    @Override
    protected String footerNote() {
        return source.footerNote();
    }

    private void billing() {
        float top = y, at = top + 4.5f;
        String[][] fields = {
            {"Name", source.name()},
            {"Address", source.address()},
            {
                "City",
                source.city()
            },
            {"TIN No.", source.taxNumber()}
        };
        for (var field : fields) {
            float height = Math.max(4.7f, lines(field[1], 101, regular, 10).size() * 4.7f);
            cb.saveState();
            cb.setLineDash(.7f * MM, .45f * MM, 0);
            line(8, at + height, 127, at + height, .1f, new Color(180, 180, 180));
            cb.restoreState();
            cell(7.5f, at, 18, 4.7f, field[0], regular, 10, Element.ALIGN_LEFT, Color.BLACK);
            multi(25.5f, at, 101, 4.7f, field[1], regular, 10, Element.ALIGN_LEFT);
            at += height;
        }
        float height = Math.max(26, at - top + 2);
        round(6, top, 123, height, 4);
        round(131, top, 72, height, 4);
        rect(9, top - 2.3f, 24, 4.6f, Color.WHITE, null, 0, false);
        cell(
                9,
                top - 2.3f,
                24,
                4.6f,
                "Customer",
                regular,
                10,
                Element.ALIGN_CENTER,
                Color.BLACK);
        cb.saveState();
        cb.setLineDash(.7f * MM, .45f * MM, 0);
        for (int i = 1; i <= 4; i++)
            line(
                    133,
                    top + 4.5f + i * 4.7f,
                    201,
                    top + 4.5f + i * 4.7f,
                    .1f,
                    new Color(180, 180, 180));
        cb.restoreState();
        cell(134, top + 4.5f, 18, 4.7f, "Date", regular, 10, Element.ALIGN_LEFT, Color.BLACK);
        var date = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH);
        cell(
                153,
                top + 4.5f,
                47,
                4.7f,
                date.format(source.date()),
                regular,
                10,
                Element.ALIGN_CENTER,
                Color.BLACK);
        cell(
                134,
                top + 13.9f,
                24,
                4.7f,
                source.deadlineLabel(),
                regular,
                7.5f,
                Element.ALIGN_LEFT,
                Color.BLACK);
        cell(
                158,
                top + 13.9f,
                42,
                4.7f,
                source.deadline() == null ? "" : date.format(source.deadline()),
                regular,
                7.5f,
                Element.ALIGN_CENTER,
                Color.BLACK);
        y = top + height + 4;
    }

    private void itemsHeader() {
        itemsStarted = true;
        float top = y, bodyTop = top + 5;
        tableBottom = Math.max(160, bodyTop + 15);
        String[] labels = {
            "Item", "Description", "Total Cost", "Amount in " + source.currency()
        };
        float[] widths = {19, 110, 28.5f, 39.5f};
        tableFrame(top, tableBottom, widths, 3);
        float x = 6;
        for (int i = 0; i < 4; i++) {
            cell(
                    x,
                    top,
                    widths[i],
                    5,
                    labels[i],
                    bold,
                    9.5f,
                    Element.ALIGN_CENTER,
                    Color.BLACK);
            x += widths[i];
        }
        y = bodyTop + 5.4f;
    }

    private void item(int number, String description, String amount) throws DocumentException {
        boolean first = true;
        var remaining = new ArrayDeque<>(lines(description, 110, bold, 10));
        while (!remaining.isEmpty()) {
            if (y + 5.2f > tableBottom + .001f) next();
            int count = Math.max(1, (int) Math.floor((tableBottom - y + .001f) / 5.2f));
            float top = y;
            if (first) {
                cell(
                        6,
                        top,
                        19,
                        5.2f,
                        Integer.toString(number),
                        regular,
                        10,
                        Element.ALIGN_CENTER,
                        Color.BLACK);
                for (float[] col : new float[][] {{135, 28.5f}, {163.5f, 39.5f}}) {
                    float size = 11;
                    while (width(amount, bold, size) > col[1] - 2 && size > 7.5f) size -= .25f;
                    cell(
                            col[0],
                            top,
                            col[1],
                            5.2f,
                            amount,
                            bold,
                            size,
                            Element.ALIGN_RIGHT,
                            Color.BLACK);
                }
            }
            for (int i = 0; i < count && !remaining.isEmpty(); i++) {
                cell(
                        25,
                        y,
                        110,
                        5.2f,
                        remaining.removeFirst(),
                        bold,
                        10,
                        Element.ALIGN_LEFT,
                        Color.BLACK);
                y += 5.2f;
            }
            first = false;
        }
    }

    private void closing() throws DocumentException {
        float base = tableBottom;
        itemsStarted = false;
        if (base + 79 > H - 7) {
            next();
            billing();
            base = 160;
        }
        rect(163.5f, base, 39.5f, 25, Color.CYAN, null, 0, false);
        cb.saveState();
        cb.setLineDash(.7f * MM, .45f * MM, 0);
        for (float x : new float[] {163.5f, 203})
            line(x, base, x, base + 25, .15f, new Color(80, 80, 80));
        for (int i = 0; i <= 5; i++)
            line(163.5f, base + i * 5, 203, base + i * 5, .15f, new Color(80, 80, 80));
        cb.restoreState();
        for (int i : new int[] {0, 20}) {
            cell(
                    135,
                    base + i,
                    28.5f,
                    5,
                    i == 0 ? "SubTotal" : "TOTAL",
                    i == 0 ? regular : bold,
                    9,
                    Element.ALIGN_RIGHT,
                    Color.BLACK);
            cell(
                    163.5f,
                    base + i,
                    39.5f,
                    5,
                    source.amount(),
                    bold,
                    10.5f,
                    Element.ALIGN_RIGHT,
                    Color.BLACK);
        }
        float top = base + 6;
        round(6, top, 99, 46, 7);
        rect(12, top - 2.3f, 34, 4.6f, Color.WHITE, null, 0, false);
        cell(
                12,
                top - 2.3f,
                34,
                4.6f,
                "Payment Details",
                regular,
                10,
                Element.ALIGN_CENTER,
                Color.BLACK);
        String[] methods = {"CASH", "CHEQUE", "BANK_TRANSFER"},
                labels = {"Cash", "Cheque", "Bank Transfer"};
        for (int i = 0; i < 3; i++) {
            float at = top + 4 + i * 5;
            rect(18, at, 3, 3, null, Color.BLACK, .2f, false);
            if (source.paymentMethod().equals(methods[i])) {
                line(18.4f, at + 1.4f, 19.2f, at + 2.3f, .2f, Color.BLACK);
                line(19.2f, at + 2.3f, 20.6f, at + .5f, .2f, Color.BLACK);
            }
            cell(
                    29.5f,
                    at - .6f,
                    71.5f,
                    4.2f,
                    labels[i],
                    regular,
                    10,
                    Element.ALIGN_LEFT,
                    Color.BLACK);
        }
        if (source.invoicePaymentInstructions()) {
            String[][] bank = {
                {"Name:", "Computer Resources T. Limited"},
                {"Bank", "CRDB Bank A/c No. 015C943810800"}
            };
            for (int i = 0; i < 2; i++) {
                cell(
                        7.5f,
                        top + 21 + i * 5,
                        18.5f,
                        4.5f,
                        bank[i][0],
                        bold,
                        10,
                        Element.ALIGN_LEFT,
                        Color.BLACK);
                cell(
                        26,
                        top + 21 + i * 5,
                        77.5f,
                        4.5f,
                        bank[i][1],
                        bold,
                        10,
                        Element.ALIGN_LEFT,
                        Color.BLACK);
            }
            cell(25, top + 31, 75, 4, "Bank Name:", bold, 10, Element.ALIGN_CENTER, Color.BLACK);
            cell(7.5f, top + 36, 18.5f, 4.5f, "Details", bold, 10, Element.ALIGN_LEFT, Color.BLACK);
            cell(
                    26,
                    top + 36,
                    77.5f,
                    4.5f,
                    "NMB Bank A/c No. 40810042746",
                    bold,
                    10,
                    Element.ALIGN_LEFT,
                    Color.BLACK);
        }
        rect(
                129,
                base + 32,
                74,
                21,
                new Color(235, 235, 235),
                new Color(100, 100, 100),
                .15f,
                true);
        cell(
                130,
                base + 32.5f,
                72,
                4,
                "Office Use Only",
                regular,
                8,
                Element.ALIGN_LEFT,
                Color.BLACK);
        if (stamp != null) image(stamp, 154, base + 24, 50);
        String currency =
                Map.of(
                                "TZS",
                                "TANZANIA SHILLINGS",
                                "USD",
                                "US DOLLARS",
                                "KES",
                                "KENYA SHILLINGS",
                                "EUR",
                                "EUROS",
                                "GBP",
                                "POUNDS STERLING")
                        .get(source.currency());
        cell(
                42,
                base + 66,
                120,
                5,
                "THE ABOVE FIGURES ARE IN " + currency,
                italic,
                10,
                Element.ALIGN_CENTER,
                Color.BLACK);
        if (!source.notes().isEmpty()) {
            next();
            cell(6, y, 197, 7, source.notesTitle(), bold, 10, Element.ALIGN_LEFT, Color.BLACK);
            y += 7;
            for (String paragraph : source.notes().replace("\r", "").split("\n", -1)) {
                var wrapped = lines(paragraph, 197, regular, 9);
                for (int i = 0; i < wrapped.size(); i++) {
                    if (y + 5 > H - 12) next();
                    String text = wrapped.get(i);
                    long spaces = text.chars().filter(c -> c == ' ').count();
                    wordSpacing =
                            i < wrapped.size() - 1 && spaces > 0
                                    ? (195 - width(text, regular, 9)) / spaces
                                    : 0;
                    cell(6, y, 197, 5, text, regular, 9, Element.ALIGN_LEFT, Color.BLACK);
                    wordSpacing = 0;
                    y += 5;
                }
            }
        }
    }

}
