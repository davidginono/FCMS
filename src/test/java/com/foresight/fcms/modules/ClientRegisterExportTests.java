package com.foresight.fcms.modules;

import static org.junit.jupiter.api.Assertions.*;

import com.foresight.fcms.accounting.service.AccountingDocumentPdfService;
import com.foresight.fcms.client.service.ClientProfileService;
import com.foresight.fcms.client.service.ClientProfileService.Profile;
import com.foresight.fcms.client.view.ClientRegisterExport;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.ByteArrayInputStream;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

class ClientRegisterExportTests {
    @Test
    void unknownJoiningDateIsLocalizedInBothExportFormats() throws Exception {
        var messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        var exports = new ClientRegisterExport(messages);
        var category = ClientProfileService.category("saccos");
        var profile = new Profile(7, "SAC-7", "SAC-7", null, "", null, null, null, null,
                null, false, "ACTIVE", 0);
        for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("sw"))) {
            String expected = messages.getMessage("client.profile.unknownDate", null, locale);
            assertEquals(expected, exports.statement(category, List.of(profile), locale)
                    .rows().getFirst().cells().get(1));
            try (var book = new XSSFWorkbook(new ByteArrayInputStream(exports.excel(List.of(profile), locale)))) {
                assertEquals(expected, book.getSheetAt(0).getRow(1).getCell(1).getStringCellValue());
            }
        }
    }

    @Test
    void allCategoriesExportTheirProfileColumnsOnStatementPaper() throws Exception {
        var messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        var exports = new ClientRegisterExport(messages);
        var pdf = new AccountingDocumentPdfService(messages);
        for (String slug : List.of("saccos", "amcos", "unions", "microfinance", "others")) {
            var category = ClientProfileService.category(slug);
            var profile = new Profile(12, category.number(12), "Synthetic Client",
                    LocalDate.of(2026, 11, 18), "Fixture Region", 82, "Fixture Contact",
                    "+255 000", "test@example.invalid", "SIGNED", true, "ACTIVE", 1);
            for (Locale locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("sw"))) {
                var document = exports.statement(category, List.of(profile), locale);
                assertEquals(7, document.columns().size());
                assertEquals(7, document.rows().getFirst().cells().size());
                var bytes = pdf.statement(document, locale);
                var reader = new PdfReader(bytes);
                try {
                    assertEquals(841.89, reader.getPageSize(1).getWidth(), .03);
                    assertEquals(595.28, reader.getPageSize(1).getHeight(), .03);
                    var text = new PdfTextExtractor(reader).getTextFromPage(1);
                    for (String value : List.of(profile.number(), "Synthetic Client", "18/11/2026",
                            "Fixture Region", "Fixture Contact", "82", "test@example.invalid")) {
                        assertTrue(text.contains(value), value);
                    }
                    assertTrue(text.contains(messages.getMessage("client.profile.contract.SIGNED", null, locale)));
                    assertFalse(text.contains("Annual Fee"));
                } finally {
                    reader.close();
                }
                if (slug.equals("saccos") && locale.equals(Locale.ENGLISH)) {
                    var output = Path.of(".verification/client-register-statement");
                    Files.createDirectories(output);
                    Files.write(output.resolve("saccos.pdf"), bytes);
                }
            }
        }
    }

    @Test
    void excelUsesTypedCellsAndRetainsFormulaLikeNamesAsText() throws Exception {
        var messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        var date = LocalDate.of(2026, 11, 18);
        var profile = new Profile(5, "AMC-5", "=SUM(1,2)", date,
                "Region", 35, null, null, "fixture@example.invalid", null, false, "ACTIVE", 0);
        byte[] contents = new ClientRegisterExport(messages).excel(List.of(profile), Locale.ENGLISH);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(contents))) {
            var sheet = book.getSheetAt(0);
            var row = sheet.getRow(1);
            assertEquals(7, sheet.getRow(0).getLastCellNum());
            assertEquals("Date of joining", sheet.getRow(0).getCell(1).getStringCellValue());
            assertEquals(CellType.STRING, row.getCell(0).getCellType());
            assertEquals("=SUM(1,2)", row.getCell(0).getStringCellValue());
            assertEquals(date, row.getCell(1).getLocalDateTimeCellValue().toLocalDate());
            assertEquals(35, row.getCell(4).getNumericCellValue());
            assertEquals("fixture@example.invalid", row.getCell(5).getStringCellValue());
            assertEquals("AMC-5", row.getCell(6).getStringCellValue());
        }
    }
}
