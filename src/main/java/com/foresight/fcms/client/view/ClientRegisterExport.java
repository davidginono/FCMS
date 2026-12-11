package com.foresight.fcms.client.view;

import com.foresight.fcms.accounting.dto.StatementDocument;
import com.foresight.fcms.client.service.ClientProfileService.Category;
import com.foresight.fcms.client.service.ClientProfileService.Profile;
import com.foresight.fcms.shared.view.ApplicationTimestamps;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

@Component
public class ClientRegisterExport {
    private static final List<String> LABELS = List.of("common.name", "client.profile.joined",
            "client.region", "client.contract", "client.profile.members", "client.profile.contacts",
            "client.profile.number");
    private final MessageSource messages;

    public ClientRegisterExport(MessageSource messages) { this.messages = messages; }

    public StatementDocument statement(Category category, List<Profile> profiles, Locale locale) {
        String title = category.title().isBlank()?label("client.category." + category.table(), locale):category.title();
        float[] weights = {.23f,.12f,.13f,.15f,.10f,.19f,.08f};
        var headings = headings(locale);
        var columns = java.util.stream.IntStream.range(0, headings.size())
                .mapToObj(i -> new StatementDocument.Column(headings.get(i), i == 4, weights[i]))
                .toList();
        var rows = profiles.stream().map(p -> new StatementDocument.Row(
                cells(p, locale), false, false, "", null, null)).toList();
        var header = new StatementDocument.Header("FCMS", title, "", "", "", List.of());
        return new StatementDocument(title, "statement", true, 0, header, columns, rows,
                rows.isEmpty() ? label("common.noRecords", locale) : "", List.of());
    }

    public byte[] excel(List<Profile> profiles, Locale locale) {
        return excel(profiles,locale,List.of());
    }

    public byte[] excel(List<Profile> profiles,Locale locale,List<com.foresight.fcms.catalog.CatalogService.Field> fields) {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet(label("nav.clients", locale));
            var header = workbook.createCellStyle();
            var font = workbook.createFont();
            font.setBold(true);
            header.setFont(font);
            var dates = workbook.createCellStyle();
            dates.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
            CellStyle contacts = workbook.createCellStyle();
            contacts.setWrapText(true);
            var labels = new java.util.ArrayList<>(headings(locale));
            fields.forEach(field->labels.add(field.label(locale)));
            var headings = sheet.createRow(0);
            int[] widths = {36, 18, 24, 26, 20, 40, 18};
            for (int col = 0; col < labels.size(); col++) {
                var cell = headings.createCell(col);
                cell.setCellValue(labels.get(col));
                cell.setCellStyle(header);
                sheet.setColumnWidth(col, 256 * (col<widths.length?widths[col]:26));
            }
            int index = 1;
            for (var profile : profiles) {
                var row = sheet.createRow(index++);
                var values = cells(profile, locale);
                for (int col = 0; col < values.size(); col++)
                    row.createCell(col).setCellValue(values.get(col));
                if (profile.entryDate() != null) {
                    row.getCell(1).setCellValue(profile.entryDate());
                    row.getCell(1).setCellStyle(dates);
                }
                if (profile.memberCount() != null) row.getCell(4).setCellValue(profile.memberCount());
                row.getCell(5).setCellStyle(contacts);
                for(int column=0;column<fields.size();column++) {
                    var field=fields.get(column);
                    String value=profile.values().get(Long.toString(field.id()));
                    if(value==null || value.isEmpty()) continue;
                    var cell=row.createCell(widths.length+column);
                    switch(field.type()) {
                        case "INTEGER","DECIMAL" -> {
                            var number=new java.math.BigDecimal(value);
                            if(number.stripTrailingZeros().precision()<=15) cell.setCellValue(number.doubleValue());
                            else cell.setCellValue(value);
                        }
                        case "DATE" -> {cell.setCellValue(java.time.LocalDate.parse(value));cell.setCellStyle(dates);}
                        case "BOOLEAN" -> cell.setCellValue(Boolean.parseBoolean(value));
                        default -> cell.setCellValue(value);
                    }
                }
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new CellRangeAddress(0, index - 1, 0, labels.size() - 1));
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Unable to write client workbook", e);
        }
    }

    private List<String> headings(Locale locale) { return LABELS.stream().map(k -> label(k, locale)).toList(); }

    private List<String> cells(Profile p, Locale locale) {
        String contract = label(p.attached() ? "client.profile.attached" : "client.profile.noAttachment", locale);
        if (p.contractStatus() != null && !p.contractStatus().isBlank())
            contract = label("client.profile.contract." + p.contractStatus(), locale) + " · " + contract;
        String joiningDate = p.entryDate() == null ? label("client.profile.unknownDate", locale)
                : ApplicationTimestamps.date(p.entryDate());
        return List.of(p.name(), joiningDate,
                p.region(), contract, Objects.toString(p.memberCount(), ""),
                Stream.of(p.contactName(), p.phone(), p.email()).filter(Objects::nonNull)
                        .filter(value -> !value.isBlank()).collect(Collectors.joining("\n")),
                p.number());
    }

    private String label(String key, Locale locale) { return messages.getMessage(key, null, locale); }
}
