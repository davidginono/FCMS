package com.foresight.fcms.shared.view;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import java.awt.Color;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.io.ClassPathResource;

/** The FCMS invoice and proforma paper, logo, ribbons, and drawing geometry. */
public abstract class InvoiceStationery {
    protected static final float MM = 72f / 25.4f, H = 249;
    protected final Document document;
    protected final PdfWriter writer;
    protected final BaseFont regular, bold, italic, boldItalic, unicode;
    protected final Color blue = new Color(49, 82, 238);
    private final Color boxBlue = new Color(35, 35, 220);
    private final Image logo;
    private final String title, numberLabel, number;
    protected PdfContentByte cb;
    protected float y, wordSpacing;

    protected InvoiceStationery(String title, String numberLabel, String number, OutputStream out)
            throws IOException, DocumentException {
        this.title = title;
        this.numberLabel = numberLabel;
        this.number = number;
        document = new Document(new Rectangle(210 * MM, H * MM), 0, 0, 0, 0);
        writer = PdfWriter.getInstance(document, out);
        regular = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false);
        bold = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.WINANSI, false);
        italic = BaseFont.createFont(BaseFont.HELVETICA_OBLIQUE, BaseFont.WINANSI, false);
        boldItalic =
                BaseFont.createFont(BaseFont.HELVETICA_BOLDOBLIQUE, BaseFont.WINANSI, false);
        try (var f =
                new ClassPathResource("report-fonts/NotoSans-Regular.ttf").getInputStream()) {
            unicode =
                    BaseFont.createFont(
                            "NotoSans-Regular.ttf",
                            BaseFont.IDENTITY_H,
                            true,
                            false,
                            f.readAllBytes(),
                            null);
        }
        logo = artwork("invoice-company-logo.png");
        document.addTitle(title);
        document.addAuthor("Computer Resources (T) Limited");
        document.addCreator("FCMS");
    }

    protected static Image artwork(String file) throws IOException {
        try (var stream = new ClassPathResource("sales-stationery/" + file).getInputStream()) {
            return Image.getInstance(stream.readAllBytes());
        }
    }

    public final void start() throws DocumentException {
        document.open();
        cb = writer.getDirectContent();
        header();
    }

    protected final void next() throws DocumentException {
        footer();
        document.newPage();
        cb = writer.getDirectContent();
        header();
        continuation();
    }

    protected void continuation() throws DocumentException {}
    protected String footerNote() { return ""; }

    public final void finish() {
        footer();
        document.close();
    }

    protected BaseFont face(String text, BaseFont requested) {
        return text.codePoints().allMatch(requested::charExists) ? requested : unicode;
    }

    protected float width(String text, BaseFont requested, float size) {
        return face(text, requested).getWidthPoint(text, size) / MM;
    }

    protected void line(float x1, float y1, float x2, float y2, float thickness, Color color) {
        cb.setLineWidth(thickness * MM);
        cb.setColorStroke(color);
        cb.moveTo(x1 * MM, (H - y1) * MM);
        cb.lineTo(x2 * MM, (H - y2) * MM);
        cb.stroke();
    }

    protected void rect(
            float x,
            float top,
            float w,
            float h,
            Color fill,
            Color stroke,
            float thickness,
            boolean dashed) {
        cb.saveState();
        cb.setLineWidth(thickness * MM);
        if (dashed) cb.setLineDash(.7f * MM, .45f * MM, 0);
        if (fill != null) cb.setColorFill(fill);
        if (stroke != null) cb.setColorStroke(stroke);
        cb.rectangle(x * MM, (H - top - h) * MM, w * MM, h * MM);
        if (fill != null && stroke != null) cb.fillStroke();
        else if (fill != null) cb.fill();
        else cb.stroke();
        cb.restoreState();
    }

    protected void round(float x, float top, float w, float h, float radius) {
        cb.setColorStroke(boxBlue);
        cb.setLineWidth(.35f * MM);
        cb.roundRectangle(x * MM, (H - top - h) * MM, w * MM, h * MM, radius * MM);
        cb.stroke();
    }

    protected void cell(
            float x,
            float top,
            float w,
            float h,
            String value,
            BaseFont font,
            float size,
            int align,
            Color color) {
        if (value == null || value.isEmpty()) return;
        var f = face(value, font);
        float contentWidth = f.getWidthPoint(value, size) / MM;
        float left =
                align == Element.ALIGN_RIGHT
                        ? x + w - 1 - contentWidth
                        : align == Element.ALIGN_CENTER ? x + (w - contentWidth) / 2 : x + 1;
        cb.beginText();
        cb.setColorFill(color);
        cb.setFontAndSize(f, size);
        cb.setTextMatrix(left * MM, (H - top - h / 2) * MM - .3f * size);
        cb.setWordSpacing(wordSpacing * MM);
        cb.showText(value);
        cb.setWordSpacing(0);
        cb.endText();
    }

    protected List<String> lines(String text, float w, BaseFont font, float size) {
        var result = new ArrayList<String>();
        String value = text.replace("\r", "");
        if (value.endsWith("\n")) value = value.substring(0, value.length() - 1);
        for (String paragraph : value.split("\n", -1)) {
            if (paragraph.isEmpty()) {
                result.add("");
                continue;
            }
            int start = 0;
            while (start < paragraph.length()) {
                int end = start, lastSpace = -1;
                while (end < paragraph.length()) {
                    int next = end + Character.charCount(paragraph.codePointAt(end));
                    if (width(paragraph.substring(start, next), font, size) > w - 2) break;
                    if (paragraph.charAt(end) == ' ') lastSpace = end;
                    end = next;
                }
                if (end == paragraph.length()) {
                    result.add(paragraph.substring(start));
                    break;
                }
                if (lastSpace >= start) {
                    result.add(paragraph.substring(start, lastSpace));
                    start = lastSpace + 1;
                } else {
                    if (end == start)
                        end = start + Character.charCount(paragraph.codePointAt(start));
                    result.add(paragraph.substring(start, end));
                    start = end;
                }
            }
        }
        return result;
    }

    protected float multi(
            float x,
            float top,
            float w,
            float h,
            String value,
            BaseFont font,
            float size,
            int align) {
        for (String part : lines(value, w, font, size)) {
            cell(x, top, w, h, part, font, size, align, Color.BLACK);
            top += h;
        }
        return top;
    }

    protected void image(Image original, float x, float top, float w) throws DocumentException {
        Image copy = Image.getInstance(original);
        float h = w * copy.getHeight() / copy.getWidth();
        copy.scaleAbsolute(w * MM, h * MM);
        copy.setAbsolutePosition(x * MM, (H - top - h) * MM);
        cb.addImage(copy);
    }

    protected void ribbon(float top, float left, Float right) {
        for (float at : new float[] {top - .45f, top, top + .45f}) {
            line(6, at, left, at, .35f, blue);
            if (right != null) line(right, at, 203, at, .35f, blue);
        }
    }

    private void header() throws DocumentException {
        cb.saveState();
        cb.rectangle(2.5f * MM, (H - 20.5f) * MM, 87 * MM, 19.5f * MM);
        cb.clip();
        cb.newPath();
        image(logo, 2.5f, 1, 87);
        cb.restoreState();
        cell(
                136,
                0,
                29,
                4,
                numberLabel,
                bold,
                8,
                Element.ALIGN_LEFT,
                Color.BLACK);
        float numberBottom = 0;
        for (String text : lines(number, 38, bold, 8)) {
            cell(165, numberBottom, 38, 4, text, bold, 8, Element.ALIGN_RIGHT, Color.RED);
            numberBottom += 4;
        }
        float contactTop = Math.max(5, numberBottom + 1);
        float contactBottom =
                multi(
                        93,
                        contactTop,
                        110,
                        5,
                        "Philips Area,Moshi- Arusha Road,  Arusha City\n"
                                + "P. O. Box 16586 Arusha\n"
                                + "Tel: 027 297 9004\n"
                                + "Email: info@foresight.co.tz",
                        regular,
                        10,
                        Element.ALIGN_LEFT);
        float ribbonY = Math.max(26, contactBottom + 1);
        float titleWidth = Math.max(32, width(title, boldItalic, 11) + 8),
                left = 187 - titleWidth;
        ribbon(ribbonY, left - 1, 188f);
        cell(
                left,
                ribbonY - 3.5f,
                titleWidth,
                7,
                title,
                boldItalic,
                11,
                Element.ALIGN_CENTER,
                Color.BLACK);
        y = ribbonY + 8;
    }

    protected void footer() {
        ribbon(H - 5, 203, null);
        String note = footerNote();
        if (!note.isEmpty())
            cell(
                    6,
                    H - 12,
                    130,
                    4,
                    note,
                    italic,
                    6.5f,
                    Element.ALIGN_LEFT,
                    new Color(70, 70, 70));
    }

    protected void tableFrame(float top, float bottom, float[] widths, int highlightFrom) {
        float bodyTop = top + 5;
        float highlight = 6;
        for (int i = 0; i < highlightFrom; i++) highlight += widths[i];
        rect(highlight, bodyTop, 203 - highlight, bottom - bodyTop, Color.CYAN, null, 0, false);
        var ruleColor = new Color(80, 80, 80);
        rect(6, top, 197, bottom - top, null, ruleColor, .15f, true);
        cb.saveState();
        cb.setLineDash(.7f * MM, .45f * MM, 0);
        float boundary = 6;
        for (int i = 0; i < widths.length - 1; i++) {
            boundary += widths[i];
            line(boundary, top, boundary, bottom, .15f, ruleColor);
        }
        line(6, bodyTop, 203, bodyTop, .15f, ruleColor);
        cb.restoreState();
    }
}
