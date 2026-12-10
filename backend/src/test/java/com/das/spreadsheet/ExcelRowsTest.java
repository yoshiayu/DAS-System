package com.das.spreadsheet;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class ExcelRowsTest {
    @Test
    void preservesFormattedStudentNumbersAndSkipsHeadingRows() throws Exception {
        try (var workbook=new XSSFWorkbook(); var bytes=new ByteArrayOutputStream()) {
            var sheet=workbook.createSheet("学生");
            sheet.createRow(0).createCell(0).setCellValue("2026年度の学生名簿");
            var headers=sheet.createRow(2);
            headers.createCell(0).setCellValue("学籍番号");
            headers.createCell(1).setCellValue("氏名");
            var values=sheet.createRow(3);
            var number=values.createCell(0);
            number.setCellValue(7);
            var style=workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat("0000"));
            number.setCellStyle(style);
            values.createCell(1).setCellValue("検証 太郎");
            workbook.write(bytes);
            var input=new MockMultipartFile("file","students.xlsx","application/octet-stream",bytes.toByteArray());
            var rows=ExcelRows.read(input,Map.of("number",List.of("学籍番号"),"name",List.of("氏名")),Set.of("number","name"),"学生");
            assertEquals(1,rows.size());
            assertEquals("0007",rows.getFirst().get("number"));
            assertEquals("検証 太郎",rows.getFirst().get("name"));
            assertEquals("学生 4行目",rows.getFirst().location());
        }
    }

    @Test
    void rejectsUngradableWorkbook() {
        var file=new MockMultipartFile("file","bad.xlsx","application/octet-stream","bad data".getBytes());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->ExcelRows.read(file,Map.of(),Set.of(),"")).getStatusCode().value());
    }
}
