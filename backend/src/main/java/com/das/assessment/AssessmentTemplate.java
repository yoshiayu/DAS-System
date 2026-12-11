package com.das.assessment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

final class AssessmentTemplate {
    static final String VERSION="DAS-1";
    private static final int GRADE_COLUMN=8;
    private static final List<String> HEADERS=List.of("チーム","評価区分","学籍番号","学生氏名","学生ID",
        "評価項目ID","評価項目","配点","評価","評価証拠ID","判断理由","置き換え活動","DASテンプレート版","評価セッションID","チームID",
        "YAY標準評価基準（参照）","評価証拠名");
    private static final int[] WIDTHS={22,14,16,22,10,18,29,8,12,12,42,30};

    private AssessmentTemplate() {}

    static byte[] write(AssessmentService.View view,List<AssessmentExcel.EvidenceOption> evidence,YeasCatalog.Catalog catalog) throws IOException {
        try (var workbook=new XSSFWorkbook();var output=new ByteArrayOutputStream()) {
            var sheet=workbook.createSheet("評価明細");
            var style=workbook.createCellStyle();
            var font=workbook.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            style.setFont(font);
            style.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            heading(sheet.createRow(0),HEADERS,style);
            int rowNumber=1;
            for (var item:view.items()) {
                if (item.category().equals("TEAM")) {
                    writeItem(sheet.createRow(rowNumber++),view,item,null,catalog.criteria().get(item.code()));
                } else {
                    for (var member:view.members()) if (AssessmentService.appliesToMember(item,member)) {
                        writeItem(sheet.createRow(rowNumber++),view,item,member,catalog.criteria().get(item.code()));
                    }
                }
            }
            for (int column=0;column<WIDTHS.length;column++) sheet.setColumnWidth(column,WIDTHS[column]*256);
            sheet.setColumnWidth(15,72*256);
            sheet.setColumnWidth(16,32*256);
            for (int column:new int[]{4,12,13,14}) sheet.setColumnHidden(column,true);
            sheet.createFreezePane(0,1);
            if (rowNumber>1) {
                sheet.setAutoFilter(new CellRangeAddress(0,rowNumber-1,0,HEADERS.size()-1));
                var validation=sheet.getDataValidationHelper();
                var rule=validation.createValidation(validation.createExplicitListConstraint(
                    new String[]{"S","A","B","C","D","未実施","未評価"}),new CellRangeAddressList(1,rowNumber-1,GRADE_COLUMN,GRADE_COLUMN));
                rule.setEmptyCellAllowed(true);
                rule.setShowErrorBox(true);
                sheet.addValidationData(rule);
            }

            var guide=workbook.createSheet("記入方法・評価根拠");
            guide.setColumnWidth(0,24*256);
            guide.setColumnWidth(1,82*256);
            heading(guide.createRow(0),List.of("項目","内容"),style);
            text(guide.createRow(1),view.className(),view.teamName()+" / "+view.rubricId());
            text(guide.createRow(2),"記入欄","評価・判断理由を入力します。評価証拠は任意です。置き換え活動は個人開発の個別評価で使用できます。");
            text(guide.createRow(3),"空欄・未評価","入力欄がすべて空の行は無視されます。入力済みの評価を取り消す場合は「未評価」を選びます。");
            text(guide.createRow(4),"読み込み","評価入力画面でこのチームを選び、ファイルを読み込んで下書きを保存します。");
            if (catalog.version()!=null) text(guide.createRow(5),"参照基準",catalog.version()+(catalog.published()?"":"（暫定版）"));
            heading(guide.createRow(6),List.of("評価証拠ID","評価証拠名"),style);
            int evidenceRow=7;
            for (var option:evidence) text(guide.createRow(evidenceRow++),Long.toString(option.id()),option.title());
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static void writeItem(Row row,AssessmentService.View view,AssessmentService.Item item,AssessmentService.Member member,
                                  YeasCatalog.Criterion criterion) {
        text(row,view.teamName(),item.category(),member==null?"":member.number(),member==null?"":member.name(),
            member==null?"":Long.toString(member.id()),item.code(),item.name());
        row.createCell(7).setCellValue(item.points());
        text(row,12,VERSION,Long.toString(view.sessionId()),Long.toString(view.teamId()));
        if (criterion!=null) text(row,15,criterion.checkPoints()+" ／ "+criterion.passCondition());
    }

    private static void heading(Row row,List<String> labels,CellStyle style) {
        for (int column=0;column<labels.size();column++) {
            var cell=row.createCell(column);
            cell.setCellValue(labels.get(column));
            cell.setCellStyle(style);
        }
    }

    private static void text(Row row,String... values) { text(row,0,values); }

    private static void text(Row row,int start,String... values) {
        for (int index=0;index<values.length;index++) row.createCell(start+index).setCellValue(values[index]);
    }
}
