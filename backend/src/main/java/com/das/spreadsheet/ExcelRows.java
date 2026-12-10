package com.das.spreadsheet;

import static com.das.ApiErrors.invalid;
import java.io.IOException;
import java.text.Normalizer;
import java.util.*;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.*;
import org.springframework.web.multipart.MultipartFile;

public final class ExcelRows {
    private static final long MAX_UPLOAD = 2L*1024*1024;
    private static final int MAX_ROWS = 1000;
    private static final int HEADER_SCAN_ROWS = 15;
    private static final int MAX_COLUMNS = 64;

    static {
        ZipSecureFile.setMaxEntrySize(20L*1024*1024);
    }

    private ExcelRows() {}

    public record Row(String sheet,int number,Map<String,String> values,Set<String> uncertainNumbers) {
        public String get(String column) { return values.getOrDefault(column,""); }
        public String location() { return sheet+" "+number+"行目"; }
    }

    public static List<Row> read(MultipartFile file,Map<String,List<String>> aliases,Set<String> required,String preferredSheet) {
        String name=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);
        if (!name.endsWith(".xlsx") || file.isEmpty() || file.getSize()>MAX_UPLOAD) {
            throw invalid("2 MB以内のExcelファイル（.xlsx）を選択してください。");
        }
        try (var input=file.getInputStream(); var workbook=WorkbookFactory.create(input)) {
            if (!(workbook instanceof org.apache.poi.xssf.usermodel.XSSFWorkbook)) throw invalid("Excel形式は.xlsxを指定してください。");
            var result=new ArrayList<Row>();
            var formatter=new DataFormatter(Locale.JAPAN);
            formatter.setUseCachedValuesForFormulaCells(true);
            Sheet preferred=preferredSheet.isEmpty()?null:workbook.getSheet(preferredSheet);
            boolean found=false;
            for (Sheet sheet:workbook) {
                if (preferred!=null && sheet!=preferred) continue;
                found |= readSheet(sheet,aliases,required,formatter,result);
            }
            if (!found) throw invalid("Excel内に必要な列見出しを含むシートがありません。");
            if (result.isEmpty()) throw invalid("Excelに読み込めるデータ行がありません。");
            return List.copyOf(result);
        } catch (IOException | org.apache.poi.EncryptedDocumentException exception) {
            throw invalid("Excelを読み込めません。暗号化されていない有効な.xlsxファイルを選択してください。");
        } catch (org.apache.poi.ooxml.POIXMLException | org.apache.poi.UnsupportedFileFormatException exception) {
            throw invalid("Excelファイルの形式またはサイズを確認してください。");
        }
    }

    private static boolean readSheet(Sheet sheet,Map<String,List<String>> aliases,Set<String> required,
            DataFormatter formatter,List<Row> result) {
        Map<String,Integer> columns=Map.of();
        int start=0;
        int first=sheet.getFirstRowNum();
        for (int index=first;index<=Math.min(sheet.getLastRowNum(),first+HEADER_SCAN_ROWS-1);index++) {
            columns=findColumns(sheet.getRow(index),aliases,formatter);
            if (columns.keySet().containsAll(required)) {
                start=index+1;
                break;
            }
        }
        if (!columns.keySet().containsAll(required)) return false;
        for (var sheetRow:sheet) {
            if (sheetRow.getRowNum()<start) continue;
            var values=new HashMap<String,String>();
            var uncertainNumbers=new HashSet<String>();
            for (var column:columns.entrySet()) {
                var cell=sheetRow.getCell(column.getValue());
                String value=formatter.formatCellValue(cell).strip();
                values.put(column.getKey(),value);
                if (cell!=null && (cell.getCellType()==CellType.NUMERIC ||
                    cell.getCellType()==CellType.FORMULA && cell.getCachedFormulaResultType()==CellType.NUMERIC) &&
                    !(cell.getCellStyle().getDataFormatString().matches("0{2,40}") && value.matches("[0-9]+") &&
                        Math.abs(cell.getNumericCellValue())<1e15 && cell.getNumericCellValue()==Math.rint(cell.getNumericCellValue()))) {
                    uncertainNumbers.add(column.getKey());
                }
            }
            if (values.values().stream().noneMatch(value->!value.isEmpty())) continue;
            if (result.size()>=MAX_ROWS) throw invalid("Excelのデータ行は1,000行以内にしてください。");
            result.add(new Row(sheet.getSheetName(),sheetRow.getRowNum()+1,Map.copyOf(values),Set.copyOf(uncertainNumbers)));
        }
        return true;
    }

    private static Map<String,Integer> findColumns(org.apache.poi.ss.usermodel.Row row,Map<String,List<String>> aliases,
            DataFormatter formatter) {
        var columns=new HashMap<String,Integer>();
        var priorities=new HashMap<String,Integer>();
        if (row==null) return columns;
        for (int column=0;column<Math.min(row.getLastCellNum(),MAX_COLUMNS);column++) {
            String header=key(formatter.formatCellValue(row.getCell(column)));
            if (header.isEmpty()) continue;
            for (var mapping:aliases.entrySet()) {
                int priority=mapping.getValue().stream().map(ExcelRows::key).toList().indexOf(header);
                if (priority>=0 && priority<priorities.getOrDefault(mapping.getKey(),Integer.MAX_VALUE)) {
                    columns.put(mapping.getKey(),column);
                    priorities.put(mapping.getKey(),priority);
                }
            }
        }
        return columns;
    }

    public static String key(String value) {
        return Normalizer.normalize(value,Normalizer.Form.NFKC).strip().replaceAll("[\\s　]+","").toLowerCase(Locale.ROOT);
    }
}
