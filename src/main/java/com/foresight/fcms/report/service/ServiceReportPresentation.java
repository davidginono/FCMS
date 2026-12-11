package com.foresight.fcms.report.service;

import com.foresight.fcms.accounting.dto.StatementDocument;
import com.foresight.fcms.shared.view.ApplicationTimestamps;
import java.math.BigDecimal;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class ServiceReportPresentation {
    private final MessageSource messages;
    public ServiceReportPresentation(MessageSource messages) {this.messages=messages;}
    private String label(String key,Locale locale) { return messages.getMessage("catalog."+key,null,locale); }
    private static String money(BigDecimal value) {return String.format(Locale.ROOT,"%,.2f",value);}
    public StatementDocument document(ServiceCollectionReport.Result result,Locale locale,String context) {
        return document(result,locale,context,0,result.fees().size(),header(result,locale));
    }

    /** Preserve the statement font size and repeat client identity for every pair of fee groups. */
    public List<StatementDocument> pages(ServiceCollectionReport.Result result,Locale locale) {
        var header=header(result,locale);
        var pages=new ArrayList<StatementDocument>();
        for(int start=0;start<result.fees().size();start+=2)
            pages.add(document(result,locale,null,start,Math.min(start+2,result.fees().size()),header));
        return pages;
    }

    private StatementDocument.Header header(ServiceCollectionReport.Result result,Locale locale) {
        var q=result.query();
        var scope=new StringJoiner(" · ");
        scope.add(result.clientLabel().isBlank()?label("allClients",locale):result.clientLabel());
        if(!result.typeLabel().isBlank()) scope.add(result.typeLabel());
        if(!q.region().isBlank()) scope.add(q.region());
        if(!q.status().isBlank()) scope.add(label(q.status(),locale));
        return new StatementDocument.Header("FCMS",scope.toString(),
                label("asOf",locale)+" "+ApplicationTimestamps.date(q.asOf())+" | TZS","",
                label("generated",locale)+" "+ApplicationTimestamps.display(java.time.Instant.now()),List.of());
    }

    private StatementDocument document(ServiceCollectionReport.Result result,Locale locale,String context,
                                       int start,int end,StatementDocument.Header header) {
        var columns=new ArrayList<StatementDocument.Column>();
        float unit=1f/(4.8f+3*(end-start));
        columns.add(new StatementDocument.Column(label("clientNumber",locale),false,1.2f*unit));
        columns.add(new StatementDocument.Column(label("client",locale),false,2.2f*unit));
        for(var fee:result.fees().subList(start,end)) {
            String group=fee.name()+(fee.main()?" ("+label("mainFee",locale)+")":"");
            columns.add(new StatementDocument.Column(label("fees",locale),true,unit,group,3));
            columns.add(new StatementDocument.Column(label("amountPaid",locale),true,unit,"",0));
            columns.add(new StatementDocument.Column(label("outstanding",locale),true,unit,"",0));
        }
        columns.add(new StatementDocument.Column(label("billingStatus",locale),false,1.4f*unit));
        var rows=new ArrayList<StatementDocument.Row>();
        var q=result.query();
        for(var client:result.rows()) {
            var cells=new ArrayList<String>();
            cells.add(client.number()); cells.add(client.name());
            var drills=new HashMap<Integer,String>();
            for(int i=start;i<end;i++) {
                if(context!=null && result.journalAccess()) {
                    String link=UriComponentsBuilder.fromPath(context+"/reports/services/movements")
                            .queryParam("serviceId",q.serviceId()).queryParam("asOf",q.asOf())
                            .queryParam("clientKey",client.key()).queryParam("fieldId",result.fees().get(i).id())
                            .build().encode().toUriString();
                    for(int pos=0;pos<3;pos++) drills.put(cells.size()+pos,link);
                }
                addAmounts(cells,client.amounts().get(i));
            }
            cells.add(label(client.status(),locale));
            rows.add(new StatementDocument.Row(cells,false,false,"",null,null,null,drills));
        }
        if(!result.totals().isEmpty()) {
            var totals=new ArrayList<String>();
            totals.add(label("total",locale)); totals.add("");
            for(var value:result.totals().subList(start,end)) addAmounts(totals,value);
            totals.add("");
            rows.add(new StatementDocument.Row(totals,true,false,"",null,null));
        }
        return new StatementDocument(result.serviceLabel(),"statement",true,-1,header,columns,rows,"",List.of());
    }

    private static void addAmounts(List<String> cells,ServiceCollectionReport.Amount value) {
        cells.add(money(value.billed()));
        cells.add(money(value.paid()));
        cells.add(money(value.outstanding()));
    }

    public byte[] excel(List<StatementDocument> sections) {
        try(var book=new XSSFWorkbook();var out=new java.io.ByteArrayOutputStream()) {
            int index=0;
            for(var doc:sections) {
                String name=sections.size()==1?doc.title():(index+1)+" - "+doc.title();
                var sheet=book.createSheet(org.apache.poi.ss.util.WorkbookUtil.createSafeSheetName(name));
            var normal=book.createCellStyle();var font=book.createFont();font.setFontName("Arial");font.setFontHeightInPoints((short)10);
            normal.setFont(font);normal.setWrapText(true);normal.setVerticalAlignment(VerticalAlignment.TOP);
            var bold=book.createCellStyle();bold.cloneStyleFrom(normal);var strong=book.createFont();strong.setFontName(font.getFontName());
            strong.setFontHeightInPoints((short)10);strong.setBold(true);bold.setFont(strong);
            var amount=book.createCellStyle();amount.cloneStyleFrom(normal);amount.setDataFormat(book.createDataFormat().getFormat("#,##0.00;(#,##0.00)"));
            var total=book.createCellStyle();total.cloneStyleFrom(amount);total.setFont(strong);total.setBorderBottom(BorderStyle.THIN);
            amount.setAlignment(HorizontalAlignment.RIGHT);total.setAlignment(HorizontalAlignment.RIGHT);
            var title=book.createCellStyle();title.cloneStyleFrom(bold);title.setAlignment(HorizontalAlignment.CENTER);
            var titleFont=book.createFont();titleFont.setFontName(font.getFontName());titleFont.setFontHeightInPoints((short)15);title.setFont(titleFont);
            var numericHeading=book.createCellStyle();numericHeading.cloneStyleFrom(bold);numericHeading.setAlignment(HorizontalAlignment.RIGHT);
            var numericText=book.createCellStyle();numericText.cloneStyleFrom(normal);numericText.setAlignment(HorizontalAlignment.RIGHT);
            int n=0;
            var metadata=new ArrayList<String>();metadata.add(doc.title().toUpperCase(Locale.ROOT));metadata.addAll(doc.context());
            for(String text:metadata) {

                var row=sheet.createRow(n);row.setHeightInPoints(Math.max(17,(float)Math.ceil(text.length()/135.0)*14));
                var c=row.createCell(0);c.setCellValue(text);c.setCellStyle(n==0?title:normal);
                sheet.addMergedRegion(new CellRangeAddress(n,n,0,doc.columns().size()-1));n++;
            }
            n++;int heading=n;
            var feeRow=sheet.createRow(n++);
            int groupLines=1;
            for(int i=0;i<doc.columns().size();i++) {
                var col=doc.columns().get(i);
                if(col.span()<=1) continue;
                var cell=feeRow.createCell(i);
                cell.setCellValue(col.group());cell.setCellStyle(numericHeading);
                sheet.addMergedRegion(new CellRangeAddress(heading,heading,i,i+col.span()-1));
                groupLines=Math.max(groupLines,(int)Math.ceil(col.group().length()/(col.weight()*400)));
            }
            feeRow.setHeightInPoints(groupLines*15+5);
            var headers=sheet.createRow(n++);
            for(int i=0;i<doc.columns().size();i++) {
                var c=headers.createCell(i);c.setCellStyle(doc.columns().get(i).numeric()?numericHeading:bold);c.setCellValue(doc.columns().get(i).label());
                sheet.setColumnWidth(i,Math.min(255*256,(int)(doc.columns().get(i).weight()*170*256)));
            }
            int headerLines=doc.columns().stream().mapToInt(c->Math.max(1,(int)Math.ceil(c.label().length()/Math.max(10f,c.weight()*160)))).max().orElse(1);
            headers.setHeightInPoints(Math.min(300,headerLines*14+8));
            for(var item:doc.rows()) {
                var row=sheet.createRow(n++);int lines=1;
                for(int i=0;i<item.cells().size();i++) {
                    String value=item.cells().get(i);var c=row.createCell(i);
                    lines=Math.max(lines,(int)Math.ceil(value.length()/Math.max(10f,doc.columns().get(i).weight()*160)));
                    if(doc.columns().get(i).numeric() && !value.isEmpty()) {
                        var decimal=new BigDecimal(value.replace(",",""));
                        if(decimal.stripTrailingZeros().precision()<=15)c.setCellValue(decimal.doubleValue());else c.setCellValue(decimal.toPlainString());
                        c.setCellStyle(item.total()?total:amount);
                    } else {
                        c.setCellValue(value);
                        if(doc.columns().get(i).numeric()) c.setCellStyle(item.total()?numericHeading:numericText);
                        else c.setCellStyle(item.total()?bold:normal);
                    }
                }
                row.setHeightInPoints(Math.min(300,Math.max(16,lines*13)));
            }
            var footerRow=sheet.createRow(n+1);footerRow.setHeightInPoints(17);
            var notice=footerRow.createCell(0);notice.setCellValue(doc.notice());notice.setCellStyle(normal);
            sheet.addMergedRegion(new CellRangeAddress(n+1,n+1,0,doc.columns().size()-1));
            sheet.setDisplayGridlines(false);sheet.createFreezePane(2,heading+2);sheet.setRepeatingRows(new CellRangeAddress(heading,heading+1,-1,-1));
            sheet.getPrintSetup().setLandscape(true);sheet.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
            sheet.getPrintSetup().setFitWidth((short)1);sheet.getPrintSetup().setFitHeight((short)0);sheet.setFitToPage(true);sheet.setAutobreaks(true);
            book.setPrintArea(index++,0,doc.columns().size()-1,0,sheet.getLastRowNum());sheet.getFooter().setRight("Page &P / &N");
            }
            book.write(out);return out.toByteArray();
        } catch(java.io.IOException e) {throw new IllegalStateException("Unable to write report",e);}
    }
}
