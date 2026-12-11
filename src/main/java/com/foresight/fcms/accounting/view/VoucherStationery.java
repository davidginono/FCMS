package com.foresight.fcms.accounting.view;

import com.foresight.fcms.shared.view.InvoiceStationery;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Document;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Voucher data on the original FCMS sales stationery, including its continuation pages. */
public final class VoucherStationery extends InvoiceStationery {
    public record Field(String label, String value) {}

    public record Source(
            String title,
            String institution,
            String number,
            String status,
            List<Field> header,
            String partyTitle,
            List<Field> party,
            String detailsTitle,
            List<Field> details,
            List<String> columns,
            List<List<String>> rows,
            String wordsLabel,
            String words,
            List<Field> totals,
            String narrationLabel,
            String narration,
            String postingLabel,
            List<Field> posting,
            String pageLabel,
            String methodLabel,
            List<Field> methods) {}

    private record Item(List<String> cells, List<List<String>> text, int height) {}

    private static final float MAX_TABLE_BOTTOM = 160, MIN_TABLE_HEIGHT = 40, STEP = 5.2f;
    private final Source source;
    private final float[] columns;
    private final int amountColumn;
    private final List<PdfTemplate> pageNumbers = new ArrayList<>();
    private float tableBottom;
    private int remainingLines;
    private boolean printingRows;

    private VoucherStationery(Source source, OutputStream output) throws IOException, DocumentException {
        super(source.title(), source.header().getFirst().label(), source.number(), output);
        this.source = source;
        amountColumn = source.columns().size() == 3 ? 2 : 3;
        columns = amountColumn == 2 ? new float[] {19,138.5f,39.5f} : new float[] {19,68,52,29,29};
        writer.setPageEvent(new PdfPageEventHelper() {
            @Override
            public void onCloseDocument(PdfWriter writer, Document document) {
                for (int i = 0; i < pageNumbers.size(); i++) {
                    String page = source.pageLabel() + " " + (i + 1) + " / " + pageNumbers.size();
                    var marker = pageNumbers.get(i);
                    marker.beginText();
                    marker.setColorFill(new Color(70, 70, 70));
                    marker.setFontAndSize(face(page, italic), 6.5f);
                    marker.setTextMatrix((70 - width(page, italic, 6.5f)) * MM, 3 * MM);
                    marker.showText(page);
                    marker.endText();
                }
            }
        });
    }

    public static byte[] render(Source source) {
        try (var out = new ByteArrayOutputStream()) {
            var page = new VoucherStationery(source, out);
            var items = source.rows().stream().map(page::wrapItem).toList();
            page.remainingLines = items.stream().mapToInt(Item::height).sum();
            page.start();
            page.printingRows = true;
            page.itemsHeader();
            for (var item : items) page.printItem(item);
            page.printingRows = false;
            page.y = page.tableBottom + 6;
            page.closing();
            page.finish();
            return out.toByteArray();
        } catch (IOException | DocumentException exception) {
            throw new IllegalStateException("Voucher generation failed", exception);
        }
    }

    @Override
    protected void continuation() {
        if (printingRows) itemsHeader();
    }

    @Override
    protected String footerNote() {
        return source.institution() + "  |  " + source.status();
    }

    @Override
    protected void footer() {
        super.footer();
        var marker = cb.createTemplate(70 * MM, 6 * MM);
        cb.addTemplate(marker, 133 * MM, 5.5f * MM);
        pageNumbers.add(marker);
    }

    private void itemsHeader() {
        var left = new ArrayList<Field>();
        source.party().stream().filter(field -> !field.value().isBlank()).limit(1).forEach(left::add);
        var right = new ArrayList<>(source.header().subList(1, source.header().size()));
        source.details().stream().filter(field -> !field.value().contains("\n"))
                .filter(field -> !field.label().equals(source.header().get(1).label()) && !field.value().isBlank())
                .filter(field -> width(field.label() + ": " + field.value(), regular, 9) < 69)
                .limit(1).forEach(right::add);
        float leftEnd = shortBox(6, 123, source.partyTitle(), left);
        float rightEnd = shortBox(131, 72, source.detailsTitle(), right);
        y = Math.max(leftEnd, rightEnd) + 4;
        tableBottom = Math.min(MAX_TABLE_BOTTOM, y + Math.max(MIN_TABLE_HEIGHT, 11.4f + remainingLines * STEP));
        tableFrame(y, tableBottom, columns, amountColumn);
        float x = 6;
        for (int col = 0; col < columns.length; col++) {
            centered(x, y, columns[col], source.columns().get(col), bold, 9.5f);
            x += columns[col];
        }
        y += 10.4f;
    }

    private float shortBox(float x, float width, String heading, List<Field> fields) {
        float top = y;
        float at = top + 4.5f;
        for (var field : fields) {
            at = multi(x + 1.5f, at, width - 3, 4.7f,
                    field.label() + ": " + field.value(), regular, 9, Element.ALIGN_LEFT);
        }
        float height = Math.max(26, at - top + 2);
        round(x, top, width, height, 4);
        float labelWidth = Math.min(width - 6, width(heading, regular, 9) + 4);
        rect(x + 3, top - 2.3f, labelWidth, 4.6f, Color.WHITE, null, 0, false);
        centered(x + 3, top - 2.3f, labelWidth, heading, regular, 9);
        return top + height;
    }

    private Item wrapItem(List<String> cells) {
        var wrapped = new ArrayList<List<String>>();
        int height = 1;
        for (int col = 0; col < amountColumn; col++) {
            var text = lines(cells.get(col), columns[col], col == 1 ? bold : regular, 9);
            wrapped.add(text);
            height = Math.max(height, text.size());
        }
        return new Item(cells, wrapped, height);
    }

    private void printItem(Item item) throws DocumentException {
        for (int row = 0; row < item.height(); row++) {
            if (y + STEP > tableBottom) next();
            float x = 6;
            for (int col = 0; col < columns.length; col++) {
                if (col >= amountColumn) {
                    if (row == 0) right(x, y, columns[col], item.cells().get(col));
                } else if (row < item.text().get(col).size()) {
                    cell(x, y, columns[col], STEP, item.text().get(col).get(row), col == 1 ? bold : regular,
                            9, col == 0 ? Element.ALIGN_CENTER : Element.ALIGN_LEFT, Color.BLACK);
                }
                x += columns[col];
            }
            y += STEP;
            remainingLines--;
        }
    }

    private void closing() throws DocumentException {
        for (var total : source.totals()) {
            rect(163.5f, y, 39.5f, 5, Color.CYAN, new Color(80,80,80), .15f, true);
            cell(92, y, 71.5f, 5, total.label(), bold, 9, Element.ALIGN_RIGHT, Color.BLACK);
            right(163.5f, y, 39.5f, total.value());
            y += 5;
        }
        y += 5;
        paragraph(source.wordsLabel(), source.words());
        paragraph(source.narrationLabel(), source.narration());
        fields(source.partyTitle(), source.party());
        fields(source.detailsTitle(), source.details());
        var methods = source.methods().stream().filter(method -> "true".equals(method.value())).map(Field::label).toList();
        if (!methods.isEmpty()) paragraph(source.methodLabel(), String.join(", ", methods));
        fields(source.postingLabel(), source.posting());
    }

    private void fields(String heading, List<Field> fields) throws DocumentException {
        var present = fields.stream().filter(f -> !f.value().isBlank())
                .map(f -> f.label() + ": " + f.value()).toList();
        if (!present.isEmpty()) paragraph(heading, String.join("\n", present));
    }

    private void paragraph(String title, String body) throws DocumentException {
        if (body.isBlank()) return;
        var headings = lines(title, 197, bold, 9);
        if (y + 5 * (headings.size() + 1) > H - 14) next();
        for (String text : headings) detailLine(text, bold, Color.BLACK);
        for (String text : lines(body, 197, regular, 9)) detailLine(text, regular, Color.BLACK);
        y += 2;
    }

    private void detailLine(String text, com.lowagie.text.pdf.BaseFont font, Color color)
            throws DocumentException {
        if (y + 5 > H - 14) next();
        cell(6, y, 197, 5, text, font, 9, Element.ALIGN_LEFT, color);
        y += 5;
    }

    private void centered(float x, float top, float w, String text,
            com.lowagie.text.pdf.BaseFont font, float size) {
        cell(x, top, w, 5, text, font, fit(text,w,font,size), Element.ALIGN_CENTER, Color.BLACK);
    }

    private void right(float x, float top, float width, String text) {
        cell(x, top, width, STEP, text, bold, fit(text,width,bold,10.5f), Element.ALIGN_RIGHT, Color.BLACK);
    }

    private float fit(String text, float width, com.lowagie.text.pdf.BaseFont font, float size) {
        float measured = width(text,font,size);
        return measured > width - 2 ? size * (width - 2) / measured : size;
    }
}
