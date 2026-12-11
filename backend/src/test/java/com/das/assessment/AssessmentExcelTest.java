package com.das.assessment;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class AssessmentExcelTest {
    @Test
    void resolvesOfficialItemsStudentsAndEvidenceWithoutSaving() throws Exception {
        var result=AssessmentExcel.preview(file(new String[][]{
            {"評価項目ID","学籍番号","評価","根拠名","判断理由","チーム"},
            {"TEAM-01","","Ａ","動作記録","要件を照合","対象"},
            {"TL-01","","S","動作記録","技術選定を確認","対象"},
            {"INDIVIDUAL-01","0002","未実施","動作記録","成果物を確認","対象"},
            {"INDIVIDUAL-01","0001","未評価","","","対象"},
            {"TEAM-01","","C","動作記録","二重登録","対象"},
            {"INDIVIDUAL-01","9999","S","動作記録","別の学生","対象"},
            {"TEAM-01","","S","動作記録","別のチーム","他チーム"},
        }),assessment(),List.of(new AssessmentExcel.EvidenceOption(10,"動作記録")));
        assertEquals(4,result.marks().size());
        assertEquals(2,result.issues().size());
        assertEquals(1,result.skipped());
        assertEquals(new AssessmentService.Change(0,"TEAM-01",Scoring.Grade.A,10L,"要件を照合",null),result.marks().get(0).change());
        assertEquals(new BigDecimal("4.0"),result.marks().get(0).points());
        assertEquals(11,result.marks().get(1).change().studentKey());
        assertEquals(12,result.marks().get(2).change().studentKey());
        assertEquals(Scoring.Grade.NOT_DONE,result.marks().get(2).change().grade());
        assertNull(result.marks().get(3).change().grade());
        assertNull(result.marks().get(3).points());
        assertEquals("評価明細 6行目",result.issues().getFirst().location());
        assertTrue(assessment().marks().isEmpty());
    }

    @Test
    void importsEvaluationDetailsFromReportAndRejectsUnassignedRoles() throws Exception {
        var result=AssessmentExcel.preview(file(new String[][]{
            {"チーム","学生ID","評価項目","配点","評価","得点","根拠ID","判断理由"},
            {"対象","0","要件定義","5","A","999","10","要件を照合"},
            {"対象","12","技術選定・システム構成","8","S","8","10","別の役職"},
            {"対象","11","技術選定・システム構成","8","S","8","11","別の根拠"}
        }),assessment(),List.of(new AssessmentExcel.EvidenceOption(10,"動作記録")));
        assertEquals(1,result.marks().size());
        assertEquals(new BigDecimal("4.0"),result.marks().getFirst().points());
        assertEquals(2,result.issues().size());
    }

    @Test
    void roundTripsFilledTemplateRowsAndLeavesOtherRowsBlank() throws Exception {
        var view=assessment();
        var evidence=List.of(new AssessmentExcel.EvidenceOption(10,"動作記録"));
        byte[] template=AssessmentTemplate.write(view,evidence,new YeasCatalog.Catalog(null,false,0,java.util.Map.of()));
        var blank=AssessmentExcel.preview(upload(template),view,evidence);
        assertTrue(blank.marks().isEmpty());
        assertTrue(blank.issues().isEmpty());
        assertEquals(4,blank.blank());
        try (var book=new XSSFWorkbook(new java.io.ByteArrayInputStream(template));var bytes=new ByteArrayOutputStream()) {
            var sheet=book.getSheet("評価明細");
            assertEquals("0001",sheet.getRow(2).getCell(2).getStringCellValue());
            assertEquals("TL-01",sheet.getRow(2).getCell(5).getStringCellValue());
            assertEquals(8,sheet.getRow(2).getCell(7).getNumericCellValue());
            assertEquals(1,sheet.getDataValidations().size());
            assertEquals("動作記録",book.getSheet("記入方法・評価根拠").getRow(7).getCell(1).getStringCellValue());
            var role=sheet.getRow(2);
            role.createCell(8).setCellValue("A");
            role.createCell(9).setCellValue("10");
            role.createCell(10).setCellValue("資料を照合");
            sheet.getRow(3).createCell(8).setCellValue("未評価");
            book.write(bytes);
            var preview=AssessmentExcel.preview(upload(bytes.toByteArray()),view,evidence);
            assertEquals(2,preview.blank());
            assertTrue(preview.issues().isEmpty());
            assertEquals(new AssessmentService.Change(11,"TL-01",Scoring.Grade.A,10L,"資料を照合",null),preview.marks().getFirst().change());
            assertNull(preview.marks().getLast().change().grade());
            var sharedName=new AssessmentService.View(view.sessionId(),99L,view.teamName(),view.className(),view.rubricId(),view.phase(),
                view.revision(),false,view.items(),view.members(),view.marks(),view.result());
            var otherTeam=AssessmentExcel.preview(upload(bytes.toByteArray()),sharedName,evidence);
            assertEquals(1,otherTeam.issues().size());
            assertTrue(otherTeam.marks().isEmpty());
        }
    }

    @Test
    void importsAssessmentWithoutOptionalEvidence() throws Exception {
        var preview=AssessmentExcel.preview(file(new String[][]{
            {"評価項目ID","評価","評価証拠ID","評価証拠名","判断理由","YAY標準評価基準（参照）","配点"},
            {"TEAM-01","A","","","講師が成果を直接確認","この列は参照情報","999"}
        }),assessment(),List.of());
        assertTrue(preview.issues().isEmpty());
        assertEquals(new BigDecimal("4.0"),preview.marks().getFirst().points());
        assertNull(preview.marks().getFirst().change().evidenceId());
    }

    private AssessmentService.View assessment() {
        return new AssessmentService.View(1,1,"対象","前期クラス","2026-LATE-v1","FINAL",0,false,List.of(
            new AssessmentService.Item("TEAM-01","TEAM","要件定義","",5,1,4),
            new AssessmentService.Item("TL-01","TL","技術選定・システム構成","",8,1,5),
            new AssessmentService.Item("INDIVIDUAL-01","INDIVIDUAL","実装能力・完成度","",6,1,7)),
            List.of(new AssessmentService.Member(11,"学生甲","0001",List.of("TL")),
                new AssessmentService.Member(12,"学生乙","0002",List.of("PL"))),
            List.of(),null);
    }

    private MockMultipartFile file(String[][] rows) throws Exception {
        try (var workbook=new XSSFWorkbook(); var output=new ByteArrayOutputStream()) {
            var sheet=workbook.createSheet("評価明細");
            for(int i=0;i<rows.length;i++) {
                var row=sheet.createRow(i);
                for(int j=0;j<rows[i].length;j++) row.createCell(j).setCellValue(rows[i][j]);
            }
            workbook.write(output);
            return upload(output.toByteArray());
        }
    }

    private MockMultipartFile upload(byte[] bytes) {
        return new MockMultipartFile("file","evaluation.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",bytes);
    }
}
