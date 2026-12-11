package com.das.school;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class StudentImportFilesTest {
    @Test
    void preservesTextAndExplicitZeroPaddingAndFlagsUnformattedNumbers() throws Exception {
        try (var workbook=new XSSFWorkbook(); var bytes=new ByteArrayOutputStream()) {
            var sheet=workbook.createSheet("学生");
            var headers=sheet.createRow(0);
            headers.createCell(0).setCellValue("学籍番号");
            headers.createCell(1).setCellValue("GitHubユーザー名");
            sheet.createRow(1).createCell(0).setCellValue("001");
            var formatted=sheet.createRow(2).createCell(0);
            formatted.setCellValue(2);
            var zeroPadding=workbook.createCellStyle();
            zeroPadding.setDataFormat(workbook.createDataFormat().getFormat("000"));
            formatted.setCellStyle(zeroPadding);
            var suspect=sheet.createRow(3);
            suspect.createCell(0).setCellValue(3);
            suspect.createCell(1).setCellValue("　sample-user ");
            workbook.write(bytes);
            var rows=StudentImportFiles.excel(new MockMultipartFile("file","test.xlsx",null,bytes.toByteArray()));
            assertEquals(List.of("001","002","3"),rows.stream().map(row->row.value("studentNumber")).toList());
            assertEquals(List.of(false,false,true),rows.stream().map(StudentImportFiles.Row::uncertainNumber).toList());
            assertEquals("sample-user",rows.getLast().value("githubLogin"));
        }
    }

    @Test
    void reportsPhysicalCsvLinesAcrossBlankLinesAndQuotedNewlines() {
        String csv="\ufeff学籍番号,氏名,備考\r\n001,学生一,\"一行目\r\n二行目\"\r\n\r\n002,学生二,\r\n003,学生三\r\n";
        var rows=StudentImportFiles.csv(new MockMultipartFile("file","test.csv",null,csv.getBytes(StandardCharsets.UTF_8)));
        assertEquals(List.of(2,5,6),rows.stream().map(StudentImportFiles.Row::line).toList());
        assertEquals("002",rows.get(1).value("studentNumber"));
        assertTrue(rows.getLast().wrongColumnCount());
    }
}
