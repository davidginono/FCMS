package com.foresight.fcms.modules;

import com.foresight.fcms.report.service.ServiceCollectionReport;
import com.foresight.fcms.report.service.ServiceReportPresentation;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.junit.jupiter.api.Assertions.*;

class ServiceReportPresentationTests {
    private final LocalDate date = LocalDate.of(2026, 12, 1);
    private final ServiceReportPresentation presentation;

    ServiceReportPresentationTests() {
        var messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        presentation = new ServiceReportPresentation(messages);
    }

    @Test
    void feeGroupsKeepExactAmountsAndAuthorizedDrillsAcrossContinuationPages() throws Exception {
        var due = new BigDecimal("9999999999999999.21");
        var amount=new ServiceCollectionReport.Amount(due,BigDecimal.ZERO);
        var amounts=List.of(amount,amount,amount);
        var client=new ServiceCollectionReport.Client("type-1:2","T-2","Upendo","unpaidStatus",amounts);
        var query=new ServiceCollectionReport.Query(14L,date,"","","","",0);
        var fees=List.of(new ServiceCollectionReport.Fee(19,"Annual fee",true),
                new ServiceCollectionReport.Fee(20,"Training",false),new ServiceCollectionReport.Fee(21,"Hosting",true));
        var result=new ServiceCollectionReport.Result(query,"Wi-Fi",fees,List.of(client),amounts,false,true,"","");
        for(var locale:List.of(Locale.ENGLISH,Locale.forLanguageTag("sw"))) {
            var doc=presentation.document(result,locale,"");
            assertEquals("Wi-Fi",doc.title());
            assertEquals(12,doc.columns().size());
            assertEquals(3,doc.columns().get(2).span());
            assertTrue(doc.columns().get(2).group().contains("Annual fee"));
            var drills=doc.rows().getFirst().cellDrills();
            assertTrue(drills.get(2).contains("fieldId=19") && drills.get(5).contains("fieldId=20"));
            assertTrue(drills.get(4).contains("asOf=2026-12-01") && drills.get(4).contains("clientKey=type-1"));
            var pages=presentation.pages(result,locale);
            assertEquals(2,pages.size());
            assertTrue(pages.getLast().columns().get(2).group().contains("Hosting"));
            assertTrue(pages.getLast().rows().getFirst().cellDrills().isEmpty());
            try(var book=new XSSFWorkbook(new ByteArrayInputStream(presentation.excel(pages)))) {
                assertEquals(2,book.getNumberOfSheets());
                for(int i=0;i<2;i++) {
                    var sheet=book.getSheetAt(i);
                    var cell=sheet.getRow(sheet.getRepeatingRows().getLastRow()+1).getCell(2);
                    assertEquals(CellType.STRING,cell.getCellType());
                    assertEquals(due.toPlainString(),cell.getStringCellValue());
                    assertEquals("Arial",book.getFontAt(cell.getCellStyle().getFontIndex()).getFontName());
                    assertTrue(sheet.getPrintSetup().getLandscape());
                    assertEquals("Page &P / &N",sheet.getFooter().getRight());
                }
            }
        }
    }

    @Test
    void reportOnlyUsersCannotFollowVoucherLinks() {
        var fee=new ServiceCollectionReport.Fee(2,"Support",true);
        var amounts=List.of(new ServiceCollectionReport.Amount(BigDecimal.TEN,BigDecimal.ONE));
        var client=new ServiceCollectionReport.Client("saccos:1","SAC-1","Client","partialStatus",amounts);
        var result=new ServiceCollectionReport.Result(new ServiceCollectionReport.Query(1L,date,"","","","",0),
                "Support",List.of(fee),List.of(client),amounts,false,false,"","");
        assertTrue(presentation.document(result,Locale.ENGLISH,"").rows().getFirst().cellDrills().isEmpty());
        assertThrows(IllegalArgumentException.class,()->new ServiceCollectionReport.Query(1L,date,"","","unknown","",0));
    }
}
