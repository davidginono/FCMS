package com.foresight.fcms.modules;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.*;
import java.util.*;

/** Converts the existing readable import fixtures to actual XLSX bytes. Not an application parser. */
public final class ExcelTestWorkbooks {
    private ExcelTestWorkbooks() {}
    public static byte[] fromCsv(String source) {
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()) {
            book.getProperties().getCoreProperties().setCreated(Optional.of(java.util.Date.from(java.time.Instant.EPOCH)));
            book.getProperties().getCoreProperties().setModified(Optional.of(java.util.Date.from(java.time.Instant.EPOCH)));
            var sheet=book.createSheet("Clients");var records=new ArrayList<List<String>>();var cells=new ArrayList<String>();var cell=new StringBuilder();boolean quoted=false;
            for(int i=0;i<=source.length();i++) {
                char ch=i==source.length()?'\n':source.charAt(i);
                if(ch=='"') {if(quoted&&i+1<source.length()&&source.charAt(i+1)=='"'){cell.append('"');i++;}else quoted=!quoted;}
                else if(!quoted&&(ch==','||ch=='\n'||ch=='\r')) {
                    cells.add(cell.toString());cell.setLength(0);
                    if(ch!=','){if(cells.stream().anyMatch(v->!v.isBlank()))records.add(List.copyOf(cells));cells.clear();if(ch=='\r'&&i+1<source.length()&&source.charAt(i+1)=='\n')i++;}
                }else cell.append(ch);
            }
            for(int n=0;n<records.size();n++){var row=sheet.createRow(n);for(int c=0;c<records.get(n).size();c++)row.createCell(c).setCellValue(records.get(n).get(c));}
            book.write(out);
            // A retry fixture represents the same file bytes, including ZIP timestamps.
            try(var input=new java.util.zip.ZipInputStream(new ByteArrayInputStream(out.toByteArray()));var canonical=new ByteArrayOutputStream();var zip=new java.util.zip.ZipOutputStream(canonical)) {
                java.util.zip.ZipEntry entry;
                while((entry=input.getNextEntry())!=null){var next=new java.util.zip.ZipEntry(entry.getName());next.setTime(0);zip.putNextEntry(next);input.transferTo(zip);zip.closeEntry();}
                zip.finish();return canonical.toByteArray();
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
}
