package com.foresight.fcms.client.service;

import java.math.BigDecimal;
import com.foresight.fcms.client.category.dto.ClientCategoryForm;
import com.foresight.fcms.client.category.model.ClientCategory;
import com.foresight.fcms.client.saccos.dto.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.springframework.stereotype.Component;
import java.io.*;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipInputStream;

/** Bounded, data-only XLSX import adapter. Formulas and external relationships are never evaluated. */
@Component
public class ClientExcelParser {
    public static final int MAX_BYTES=1024*1024, MAX_ROWS=100;
    public record Column(String key,String header,String label,boolean required,String format) {}
    public List<Column> columns(String category) {
        if (!category.equals("saccos") && !category.matches("type-[1-9][0-9]*")) ClientCategory.fromSlug(category);
        var columns=new ArrayList<Column>();
        columns.add(new Column("saccosName","Name","common.name",true,"255"));
        columns.add(new Column("entryDate","Entry date","client.entryDate",true,"YYYY-MM-DD"));
        columns.add(new Column("region","Region","client.region",true,"255"));
        columns.add(new Column("memberCount","Number of members","client.profile.members",false,"0"));
        columns.add(new Column("contactName","Contact name","client.profile.contactName",false,"150"));
        columns.add(new Column("contactPhone","Phone","client.profile.phone",false,"40"));
        columns.add(new Column("contactEmail","Email","client.profile.email",false,"190"));
        columns.add(new Column("contractStatus","Contract status","client.profile.contractStatus",false,"PENDING / SIGNED / EXPIRED"));
        if(!category.equals("others"))columns.add(new Column("financialYear","Financial year","report.year",true,"2026"));
        columns.add(new Column("operationalStatus","Operational status","client.operationalStatus",false,"ACTIVE / INACTIVE"));
        return List.copyOf(columns);
    }
    public byte[] template(String category) { return template(columns(category)); }
    public byte[] template(List<Column> cols) {
        try(var workbook=new XSSFWorkbook();var out=new ByteArrayOutputStream()) {
            var sheet=workbook.createSheet("Clients");
            var header=sheet.createRow(0);header.setHeightInPoints(32);
            var heading=workbook.createCellStyle();heading.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());heading.setFillPattern(FillPatternType.SOLID_FOREGROUND);heading.setWrapText(true);
            var font=workbook.createFont();font.setBold(true);font.setColor(IndexedColors.WHITE.getIndex());heading.setFont(font);
            var text=workbook.createCellStyle();text.setDataFormat(workbook.createDataFormat().getFormat("@"));text.setWrapText(true);
            var amount=workbook.createCellStyle();amount.setDataFormat(workbook.createDataFormat().getFormat("#,##0.00"));
            var date=workbook.createCellStyle();date.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));

            for(int i=0;i<cols.size();i++) {
                var col=cols.get(i);var cell=header.createCell(i);cell.setCellValue(col.header());cell.setCellStyle(heading);
                sheet.setColumnWidth(i,(Set.of("saccosName","region").contains(col.key())?28:22)*256);
                sheet.setDefaultColumnStyle(i,col.format().equals("0.00")?amount:col.format().equals("YYYY-MM-DD")?date:text);
                if(Set.of("paymentStatus","operationalStatus").contains(col.key())) {
                    var helper=sheet.getDataValidationHelper();
                    var constraint=helper.createExplicitListConstraint(col.key().equals("paymentStatus")?new String[]{"PAID","UNPAID","PENDING"}:new String[]{"ACTIVE","INACTIVE"});
                    var validation=helper.createValidation(constraint,new org.apache.poi.ss.util.CellRangeAddressList(1,100,i,i));validation.setShowErrorBox(true);validation.setErrorStyle(DataValidation.ErrorStyle.STOP);sheet.addValidationData(validation);
                }
            }
            sheet.createFreezePane(1,1);sheet.setAutoFilter(new CellRangeAddress(0,100,0,cols.size()-1));sheet.setZoom(90);
            workbook.write(out);return out.toByteArray();
        } catch(IOException e) {throw new IllegalStateException("Excel template unavailable",e);}
    }
    public List<SaccosImportRow> parse(String category,byte[] bytes) {
        return parse(columns(category),bytes);
    }
    public List<SaccosImportRow> parse(List<Column> cols,byte[] bytes) {
        inspectPackage(bytes,Math.max(24,cols.size()));
        try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            if(workbook.getNumberOfSheets()!=1 || !workbook.getExternalLinksTable().isEmpty() || workbook.isMacroEnabled())throw failure("import.error.file",0,"");
            var sheet=workbook.getSheetAt(0);if(sheet.getLastRowNum()>MAX_ROWS)throw failure("import.error.limit",0,"");
            var header=sheet.getRow(0);if(header==null || header.getLastCellNum()>cols.size())throw failure("import.error.header",1,"");
            var byHeader=new HashMap<String,Column>();
            for(var c:cols){byHeader.put(normalize(c.header()),c);byHeader.put(normalize(c.key()),c);}
            var headers=new ArrayList<Column>();var seen=new HashSet<String>();
            for(int n=0;n<header.getLastCellNum();n++) {
                var col=byHeader.get(normalize(value(header.getCell(n),1,"")));
                if(col==null)throw failure("import.error.header",1,"");
                if(!seen.add(col.key()))throw failure("import.error.duplicate",1,col.header());headers.add(col);
            }
            for(var c:cols)if(c.required()&&!seen.contains(c.key()))throw failure("import.error.required",1,c.header());
            var result=new ArrayList<SaccosImportRow>();
            for(int n=1;n<=sheet.getLastRowNum();n++) {
                var row=sheet.getRow(n);if(row==null)continue;
                if(row.getLastCellNum()>headers.size())throw failure("import.error.columns",n+1,"");
                var values=new LinkedHashMap<String,String>();
                for(int i=0;i<headers.size();i++)values.put(headers.get(i).key(),value(row.getCell(i),n+1,headers.get(i).header()));
                if(values.values().stream().allMatch(String::isBlank))continue;
                var parsed=new SaccosImportRow(n+1,Map.copyOf(values));validate(cols,parsed);result.add(parsed);
            }
            if(result.isEmpty())throw failure("import.error.empty",0,"");return List.copyOf(result);
        }catch(SaccosImportFailure e){throw e;}catch(IOException|RuntimeException e){throw failure("import.error.file",0,"");}
    }
    private void inspectPackage(byte[] bytes,int maxColumns) {
        if(bytes==null || bytes.length==0 || bytes.length>MAX_BYTES)throw failure("import.error.file",0,"");
        // Bound actual inflated bytes before POI materializes XML; reject duplicate names, macros,
        // embeddings and remote relationships. XML hardening remains POI's secure default.
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
            var names=new HashSet<String>();int total=0;java.util.zip.ZipEntry entry;
            while((entry=zip.getNextEntry())!=null) {
                String name=entry.getName();if(names.size()>=100 || !names.add(name) || name.contains("..") || name.startsWith("/") || name.contains("vbaProject") || name.contains("embeddings/") || name.contains("externalLinks/"))throw new IOException();
                var out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int count;
                while((count=zip.read(buffer))!=-1){total+=count;if(total>4*1024*1024 || out.size()+count>2*1024*1024)throw new IOException();out.write(buffer,0,count);}
                if(name.endsWith(".xml")||name.endsWith(".rels"))inspectXml(name,out.toByteArray(),maxColumns);
            }
            if(!names.contains("[Content_Types].xml")||!names.contains("xl/workbook.xml"))throw new IOException();
        }catch(SaccosImportFailure e){throw e;}catch(Exception e){throw failure("import.error.file",0,"");}
    }
    private void inspectXml(String part,byte[] bytes,int maxColumns) throws Exception {
        var factory=javax.xml.parsers.SAXParserFactory.newInstance();factory.setNamespaceAware(true);
        factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING,true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        var parser=factory.newSAXParser();parser.setProperty(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD,"");parser.setProperty(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        boolean sheet=part.startsWith("xl/worksheets/");
        // Validate structure before the object-model reader can allocate worksheet cells/styles.
        parser.parse(new ByteArrayInputStream(bytes),new org.xml.sax.helpers.DefaultHandler(){
            int nodes,depth,rows,cells,strings,row;String cell="";
            @Override public void startElement(String uri,String local,String qName,org.xml.sax.Attributes attributes) throws org.xml.sax.SAXException {
                if(++nodes>30000||++depth>32)throw failure("import.error.structure",0,"");
                if(local.equals("Relationship")&&"External".equalsIgnoreCase(attributes.getValue("TargetMode")))throw new org.xml.sax.SAXException("External relationship");
                if(part.equals("xl/sharedStrings.xml")&&local.equals("si")&&++strings>(MAX_ROWS+1)*maxColumns)throw failure("import.error.structure",0,"");
                if(sheet&&local.equals("row")){
                    cells=0;row=++rows;String coordinate=attributes.getValue("r");
                    if(coordinate!=null){if(!coordinate.matches("[1-9][0-9]{0,2}"))throw failure("import.error.limit",row,"");row=Integer.parseInt(coordinate);}
                    if(rows>MAX_ROWS+1||row>MAX_ROWS+1)throw failure("import.error.limit",row,"");
                }
                if(sheet&&local.equals("c")){
                    String coordinate=attributes.getValue("r");
                    if(++cells>maxColumns || coordinate!=null && (!coordinate.matches("[A-Z]{1,2}[1-9][0-9]{0,2}") || org.apache.poi.ss.util.CellReference.convertColStringToIndex(coordinate.replaceAll("[0-9]",""))>=maxColumns))throw new org.xml.sax.SAXException("Worksheet column limit");
                    cell=coordinate==null?Integer.toString(cells):coordinate;
                }
                if(sheet&&local.equals("f"))throw failure("import.error.formula",row,cell);
            }
            @Override public void endElement(String uri,String local,String qName){depth--;}
        });
    }
    private String value(Cell cell,int line,String field) {
        if(cell==null)return "";
        String text=switch(cell.getCellType()) {
            case BLANK -> "";
            case STRING -> cell.getStringCellValue().trim();
            case NUMERIC -> DateUtil.isCellDateFormatted(cell)?cell.getLocalDateTimeCellValue().toLocalDate().toString():number(cell,line,field);
            default -> throw failure("import.error.value",line,field);
        };
        if(text.length()>255 || text.codePoints().anyMatch(Character::isISOControl))throw failure("import.error.value",line,field);
        return text;
    }
    private String number(Cell cell,int line,String field) {
        String raw=((org.apache.poi.xssf.usermodel.XSSFCell)cell).getRawValue();
        if(raw==null||raw.length()>64)throw failure("import.error.value",line,field);
        var value=new BigDecimal(raw);
        if(value.precision()>32||value.scale() < -32||value.scale()>32)throw failure("import.error.value",line,field);
        return value.stripTrailingZeros().toPlainString();
    }
    private String normalize(String text){return text.toLowerCase(Locale.ROOT).replaceAll("[ _-]","");}
    private void validate(List<Column> columns,SaccosImportRow row) {
        for(var col:columns) {
            String v=row.values().getOrDefault(col.key(),"");
            try {
                if(col.required()&&v.isBlank())throw new IllegalArgumentException();
                if (col.format().matches("[1-9][0-9]{1,2}") && v.length() > Integer.parseInt(col.format())) throw new IllegalArgumentException();
                if (col.key().equals("memberCount") && !v.isBlank() && Integer.parseInt(v) < 0) throw new IllegalArgumentException();
                if (col.key().equals("contactEmail") && !v.isBlank() && !v.matches("[^@\\s]+@[^@\\s]+")) throw new IllegalArgumentException();
                if (col.key().equals("contractStatus") && !v.isBlank() && !Set.of("PENDING","SIGNED","EXPIRED").contains(v.toUpperCase(Locale.ROOT))) throw new IllegalArgumentException();
                if(col.format().equals("YYYY-MM-DD"))date(v);
                if(col.key().equals("operationalStatus")&&!v.isEmpty()&&!Set.of("ACTIVE","INACTIVE").contains(v.toUpperCase(Locale.ROOT)))throw new IllegalArgumentException();
            }catch(RuntimeException e){throw failure("import.error.value",row.line(),col.header());}
        }
    }
    private LocalDate date(String text){if(text==null||text.isBlank())return null;if(!text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new IllegalArgumentException();var date=LocalDate.parse(text);if(date.getYear()<1)throw new IllegalArgumentException();return date;}
    public com.foresight.fcms.client.dto.ClientProfileForm profileForm(SaccosImportRow row) {
        var form = new com.foresight.fcms.client.dto.ClientProfileForm();
        var values = row.values();
        for(var value:values.entrySet()) if(value.getKey().startsWith("field_"))
            form.getValues().put(value.getKey().substring(6),value.getValue());
        form.setName(values.get("saccosName"));
        form.setRegion(values.get("region"));
        form.setEntryDate(date(values.get("entryDate")));
        String count = values.getOrDefault("memberCount", "");
        if (!count.isBlank()) form.setMemberCount(Integer.valueOf(count));
        form.setContactName(values.get("contactName"));
        form.setContactPhone(values.get("contactPhone"));
        form.setContactEmail(values.get("contactEmail"));
        String contract = values.getOrDefault("contractStatus", "");
        if (!contract.isBlank()) form.setContractStatus(contract.toUpperCase(Locale.ROOT));
        String operational = values.getOrDefault("operationalStatus", "");
        if (!operational.isBlank()) form.setOperationalStatus(operational.toUpperCase(Locale.ROOT));
        return form;
    }

    private SaccosImportFailure failure(String code,int line,String field){return new SaccosImportFailure(code,line,field);}
}
