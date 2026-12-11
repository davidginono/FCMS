package com.foresight.fcms.client;

import com.foresight.fcms.client.service.ClientExcelParser;
import com.foresight.fcms.modules.ExcelTestWorkbooks;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ClientExcelParserTests {
    final ClientExcelParser excel=new ClientExcelParser();
    static final List<String> CATEGORIES=List.of("saccos","amcos","unions","microfinance","others");
    String csv(String category,String memberCount) {
        return "Name,Entry_date,Region,Number of members,Contact name,Email,Contract status,Operational_status"
                +(category.equals("others")?"":",Financial_year")+"\n=Literal client,2026-11-01,Test,"
                +memberCount+",Accounts,office@test.invalid,SIGNED,INACTIVE"
                +(category.equals("others")?"":",2026")+"\n";
    }
    @Test void templatesHaveFrozenHeadersCorrectCategoryFieldsAndNoFakeClientRows() throws Exception {
        for(var category:CATEGORIES)try(var book=new XSSFWorkbook(new ByteArrayInputStream(excel.template(category)))) {
            assertEquals(1,book.getNumberOfSheets());var sheet=book.getSheetAt(0);assertEquals(0,sheet.getLastRowNum());assertNotNull(sheet.getPaneInformation());
            var cols=excel.columns(category);assertEquals(cols.size(),sheet.getRow(0).getLastCellNum());
            assertEquals(!category.equals("others"),cols.stream().anyMatch(c->c.key().equals("financialYear")));
            assertFalse(cols.stream().anyMatch(c->Set.of("amount","annualFee","withholdingTax","paymentStatus").contains(c.key())));
            assertEquals("Name",sheet.getRow(0).getCell(0).getStringCellValue());assertFalse(book.isMacroEnabled());assertTrue(book.getExternalLinksTable().isEmpty());
            assertEquals("dd/mm/yyyy",sheet.getColumnStyle(1).getDataFormatString());
            assertTrue(cols.stream().anyMatch(c->c.key().equals("memberCount")));
        }
    }
    @Test void contactAndContractFieldsRoundTripForEveryCategory() {
        for (var category : CATEGORIES) {
            var rows = excel.parse(category,ExcelTestWorkbooks.fromCsv(csv(category,"99")));
            assertEquals(1,rows.size());
            var form = excel.profileForm(rows.getFirst());
            assertEquals("=Literal client",form.getName());
            assertEquals(99,form.getMemberCount());
            assertEquals("office@test.invalid",form.getContactEmail());
            assertEquals("SIGNED",form.getContractStatus());
            assertEquals("INACTIVE",form.getOperationalStatus());
        }
    }

    @Test void rejectsInvalidMemberCountsAndFinancialHeaders() {
        for (String value : List.of("-1","0.001","2147483648","NaN"))
            assertThrows(IllegalArgumentException.class,()->excel.parse("saccos",ExcelTestWorkbooks.fromCsv(csv("saccos",value))));
        for (String category : CATEGORIES)
            assertThrows(IllegalArgumentException.class,()->excel.parse(category,ExcelTestWorkbooks.fromCsv(csv(category,"1")
                    .replace("Number of members","Amount"))));
        assertThrows(IllegalArgumentException.class,()->excel.parse("saccos",new byte[]{1,2,3}));
        assertThrows(IllegalArgumentException.class,()->excel.parse("saccos",new byte[ClientExcelParser.MAX_BYTES+1]));
    }
    @Test void formulasExtraSheetsAndOversizedRowIndexesAreRejected() throws Exception {
        for(int mode=0;mode<3;mode++)try(var book=new XSSFWorkbook(new ByteArrayInputStream(ExcelTestWorkbooks.fromCsv(csv("saccos","1"))));var out=new ByteArrayOutputStream()) {
            if(mode==0)book.getSheetAt(0).getRow(1).getCell(3).setCellFormula("1+1");
            if(mode==1)book.createSheet("Hidden data");
            if(mode==2)book.getSheetAt(0).createRow(101).createCell(0).setCellValue("Too many");
            book.write(out);assertThrows(IllegalArgumentException.class,()->excel.parse("saccos",out.toByteArray()));
        }
    }
    @Test void nativeExcelDatesAndRawNumericCellsAreAcceptedWithoutDisplayRounding() throws Exception {
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(ExcelTestWorkbooks.fromCsv(csv("saccos","1"))));var out=new ByteArrayOutputStream()) {
            var row=book.getSheetAt(0).getRow(1);var date=row.getCell(1);date.setCellValue(java.time.LocalDate.of(2026,11,1));var style=book.createCellStyle();style.setDataFormat(book.createDataFormat().getFormat("dd/mm/yyyy"));date.setCellStyle(style);row.getCell(3).setCellValue(123);
            book.write(out);var f=excel.profileForm(excel.parse("saccos",out.toByteArray()).getFirst());assertEquals(123,f.getMemberCount());assertEquals(java.time.LocalDate.of(2026,11,1),f.getEntryDate());
        }
    }

    @Test void oversizedWorksheetStructureIsRejectedBeforeObjectModelMaterialization() throws Exception {
        byte[] original=ExcelTestWorkbooks.fromCsv(csv("saccos","1"));
        try(var input=new java.util.zip.ZipInputStream(new ByteArrayInputStream(original));var out=new ByteArrayOutputStream();var zip=new java.util.zip.ZipOutputStream(out)) {
            java.util.zip.ZipEntry entry;
            while((entry=input.getNextEntry())!=null){zip.putNextEntry(new java.util.zip.ZipEntry(entry.getName()));
                if(entry.getName().equals("xl/worksheets/sheet1.xml"))zip.write(("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData><row r=\"1\">"+"<c r=\"A1\"><v>1</v></c>".repeat(10000)+"</row></sheetData></worksheet>").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                else input.transferTo(zip);zip.closeEntry();}
            zip.finish();assertThrows(IllegalArgumentException.class,()->excel.parse("saccos",out.toByteArray()));
        }
    }
}
