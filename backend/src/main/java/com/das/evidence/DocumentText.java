package com.das.evidence;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.sl.usermodel.TextShape;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

final class DocumentText {
    private static final int MAX_CHARACTERS=12_000;
    private static final int MAX_PAGES=40;
    static { ZipSecureFile.setMaxEntrySize(20L*1024*1024); }

    record Result(String status,String text,boolean truncated) {}

    private DocumentText() {}

    static Result read(String filename,byte[] bytes) throws IOException {
        if (filename==null || bytes==null) return new Result("NO_ATTACHMENT","",false);
        String extension=filename.substring(filename.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        var buffer=new BoundedText();
        boolean truncated=false;
        try (var input=new ByteArrayInputStream(bytes)) {
            switch (extension) {
                case "md","txt" -> buffer.append(new String(bytes,StandardCharsets.UTF_8));
                case "pdf" -> {
                    try (var doc=Loader.loadPDF(bytes)) {
                        if (!doc.getCurrentAccessPermission().canExtractContent()) return new Result("RESTRICTED","",false);
                        var stripper=new PDFTextStripper();
                        stripper.setEndPage(MAX_PAGES);
                        stripper.writeText(doc,buffer);
                        truncated=doc.getNumberOfPages()>MAX_PAGES;
                    }
                }
                case "docx" -> {
                    try (var doc=new XWPFDocument(input)) {
                        for (var p:doc.getParagraphs()) buffer.append(p.getText()).append("\n");
                        for (var table:doc.getTables()) for (var row:table.getRows()) {
                            for (var cell:row.getTableCells()) buffer.append(cell.getText()).append("\t");
                            buffer.append("\n");
                        }
                    }
                }
                case "pptx" -> {
                    try (var presentation=new XMLSlideShow(input)) {
                        for (var slide:presentation.getSlides()) for (var shape:slide.getShapes()) {
                            if (shape instanceof TextShape<?,?> text) buffer.append(text.getText()).append("\n");
                        }
                    }
                }
                case "xls","xlsx" -> {
                    try (var workbook=WorkbookFactory.create(input)) {
                        var format=new DataFormatter(Locale.JAPAN);
                        format.setUseCachedValuesForFormulaCells(true);
                        for (var sheet:workbook) {
                            buffer.append(sheet.getSheetName()).append("\n");
                            for (var row:sheet) {
                                for (var cell:row) buffer.append(format.formatCellValue(cell)).append("\t");
                                buffer.append("\n");
                            }
                        }
                    }
                }
                default -> { return new Result("UNSUPPORTED","",false); }
            }
        } catch (LimitReached limit) {
            truncated=true;
        }
        String text=buffer.text.toString().strip();
        return new Result(text.isBlank()?"NO_TEXT":"EXTRACTED",text,truncated);
    }

    static String lookupKey(String value) {
        return Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}・、。]+","");
    }

    private static final class LimitReached extends IOException {}

    private static final class BoundedText extends Writer {
        private final StringBuilder text=new StringBuilder();
        @Override public void write(char[] chars,int start,int count) throws IOException {
            int remaining=MAX_CHARACTERS-text.length();
            text.append(chars,start,Math.min(count,remaining));
            if (count>remaining) throw new LimitReached();
        }
        @Override public void flush() {}
        @Override public void close() {}
    }
}
