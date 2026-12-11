package com.das.report;

import static com.das.ApiErrors.*;
import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import tools.jackson.databind.ObjectMapper;
import com.das.assessment.AssessmentService;
import com.das.auth.Access;
import com.microsoft.playwright.*;
import org.apache.commons.csv.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xddf.usermodel.chart.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

@RestController
@RequestMapping("/api/v1/reports")
class ReportController {
    private static final List<String> HEADERS = List.of("クラス","チーム","学籍番号","学生","担当役職","チーム点","役職点","個人点","総合点","ランク");
    private static final List<String> TEAM_HEADERS = List.of("チーム","アプリケーション","開発形式","合計","満点","平均","ランク","基準版","確定日時（JST）","評価者");
    private static final List<String> DETAIL_HEADERS = List.of("チーム","学生ID","評価項目","配点","評価","得点","評価証拠ID","判断理由","評価項目ID","評価区分");
    private final AssessmentService assessments;
    private final JdbcClient db;
    private final Access access;
    private final String chromium;
    private final ReportSections sections;
    private final ObjectMapper json;

    ReportController(AssessmentService assessments, JdbcClient db, Access access, ReportSections sections, ObjectMapper json,
            @Value("${DAS_CHROMIUM_PATH:}") String chromium) {
        this.assessments = assessments;
        this.db = db;
        this.access = access;
        this.chromium = chromium;
        this.sections=sections;
        this.json=json;
    }

    record Criteria(long classId,long sessionId,Long teamId,List<Long> teamIds,Long studentId,String role,String format) {}

    @PostMapping("/generate")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    ResponseEntity<byte[]> generate(@RequestBody Criteria criteria) throws IOException {
        return download(criteria.classId(),criteria.sessionId(),criteria.teamId(),criteria.teamIds(),criteria.studentId(),criteria.role(),criteria.format());
    }

    @GetMapping("/download")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    ResponseEntity<byte[]> download(@RequestParam long classId,@RequestParam long sessionId,
            @RequestParam(required=false) Long teamId,@RequestParam(required=false) List<Long> teamIds,@RequestParam(required=false) Long studentId,
            @RequestParam(required=false) String role,@RequestParam String format) throws IOException {
        access.requireClass(classId);
        if (!Set.of("csv","xlsx","pdf","json","svg","png","zip").contains(format)) throw invalid("出力形式を選択してください。");
        if (role!=null && !Set.of("PL","TL","DL","DBL","QAL").contains(role)) throw invalid("役職を確認してください。");
        if (teamId!=null && teamIds!=null) throw invalid("単一チームと複数チームは同時に指定できません。");
        if (teamIds!=null && (teamIds.isEmpty() || teamIds.stream().anyMatch(Objects::isNull))) throw invalid("出力対象のチームを選択してください。");
        List<Long> selection=teamId!=null?List.of(teamId):teamIds;
        if (selection!=null) for (long id:new LinkedHashSet<>(selection)) {
            if (access.requireTeam(id)!=classId) throw invalid("クラスとチームが一致しません。");
        }
        var ids = selection == null ? db.sql("""
                select team_id from team_assessments where class_id=? and session_id=? and finalized_at is not null order by team_id
                """).params(classId,sessionId).query(Long.class).list()
            : selection.stream().distinct().sorted().toList();
        var views = ids.stream().map(id -> assessments.view(sessionId,id)).filter(AssessmentService.View::finalized).toList();
        List<List<Object>> rows = new ArrayList<>();
        for (var view : views) {
            for (var person : view.result().individuals()) {
                if (studentId!=null && studentId!=person.studentId() || role!=null && !person.roles().contains(role)) continue;
                rows.add(List.of(view.className(),view.teamName(),person.number(),person.name(),String.join("・",person.roles()),
                    person.teamPoints(),person.rolePoints(),person.individualPoints(),person.total(),person.rank()));
            }
        }
        if (rows.isEmpty()) throw conflict("出力対象の確定済み評価がありません。");
        var analysisRows = new ArrayList<List<Object>>();
        var teamRows = new ArrayList<List<Object>>();
        var reportMetadata = new LinkedHashSet<String>();
        var selectedViews=new ArrayList<AssessmentService.View>();
        for (var view : views) {
            var members=view.members().stream().filter(person->(studentId==null || person.id()==studentId)
                && (role==null || person.roles().contains(role))).map(AssessmentService.Member::id).collect(java.util.stream.Collectors.toSet());
            if (members.isEmpty()) continue;
            selectedViews.add(view);
            var meta = db.sql("""
                select t.project_name, t.format, a.finalized_by,
                    to_char(a.finalized_at at time zone 'Asia/Tokyo','YYYY-MM-DD HH24:MI:SS') finalized_at
                from teams t join team_assessments a on t.id=a.team_id
                where a.session_id=? and t.id=? and a.finalized_at is not null
                """).params(sessionId,view.teamId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> conflict("評価が再開されました。最新の状態を確認してください。"));
            reportMetadata.add(view.teamName()+" · "+meta.get("project_name")+" · "+view.rubricId()+
                (view.yeasVersion()==null?"":" · "+view.yeasVersion())+" · "+meta.get("finalized_at")+" JST · "+meta.get("finalized_by"));
            if (studentId==null && role==null) {
                var summary=view.result().summary();
                teamRows.add(List.of(view.teamName(),meta.get("project_name"),(Integer)meta.get("format")==1?"個人開発":meta.get("format")+"名",
                    summary.total(),summary.maximum(),summary.average(),summary.rank(),view.rubricId(),meta.get("finalized_at"),meta.get("finalized_by")));
            }
            for (var mark : view.marks()) {
                if (mark.studentKey()!=0 && !members.contains(mark.studentKey())) continue;
                var item = view.items().stream().filter(row -> row.code().equals(mark.itemCode())).findFirst().orElseThrow();
                if (role!=null && !role.equals(item.category())) continue;
                analysisRows.add(List.of(view.teamName(), Long.toString(mark.studentKey()),item.name(),item.points(),
                    mark.grade().name(), mark.points(),Objects.toString(mark.evidenceId(),""),mark.comment(),item.code(),item.category()));
            }
        }
        var extra=new ArrayList<ReportSections.Table>();
        if (Set.of("pdf","xlsx","json","zip").contains(format)) {
            if (selection==null && studentId==null && role==null) extra.addAll(sections.classSummary(classId,selectedViews));
            extra.addAll(sections.build(selectedViews,rows,analysisRows,studentId==null && role==null,role));
        }
        byte[] bytes = switch (format) {
            case "xlsx" -> excel(rows,analysisRows,teamRows,reportMetadata,extra);
            case "pdf" -> pdf(rows,analysisRows,teamRows,reportMetadata,extra);
            case "json" -> serialize(rows,analysisRows,teamRows,reportMetadata,extra);
            case "svg" -> ScoreChart.bars(rows).getBytes(StandardCharsets.UTF_8);
            case "png" -> render(ScoreChart.bars(rows),true);
            case "zip" -> zip(Map.of("das-evaluation.pdf",pdf(rows,analysisRows,teamRows,reportMetadata,extra),
                "das-evaluation.xlsx",excel(rows,analysisRows,teamRows,reportMetadata,extra),
                "das-evaluation.csv",csv(rows),"das-evaluation.json",serialize(rows,analysisRows,teamRows,reportMetadata,extra),
                "das-evaluation.svg",ScoreChart.bars(rows).getBytes(StandardCharsets.UTF_8),
                "das-evaluation.png",render(ScoreChart.bars(rows),true)));
            default -> csv(rows);
        };
        MediaType content = switch (format) {
            case "xlsx" -> MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "pdf" -> MediaType.APPLICATION_PDF;
            case "json" -> MediaType.APPLICATION_JSON;
            case "svg" -> MediaType.parseMediaType("image/svg+xml");
            case "png" -> MediaType.IMAGE_PNG;
            case "zip" -> MediaType.parseMediaType("application/zip");
            default -> MediaType.parseMediaType("text/csv;charset=UTF-8");
        };
        access.audit(classId,"REPORT_EXPORTED",format);
        return ResponseEntity.ok().contentType(content)
            .headers(headers -> headers.setContentDisposition(ContentDisposition.attachment().filename("das-evaluation."+format).build()))
            .body(bytes);
    }

    @GetMapping("/class-bundle")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    ResponseEntity<byte[]> classBundle(@RequestParam(required=false) List<Long> classId) throws IOException {
        Set<Long> selection=classId==null?Set.of():Set.copyOf(classId);
        if (!selection.isEmpty()) for (long id:selection) access.requireClass(id);
        var classes=db.sql("""
            select s.id session_id,s.class_id from evaluation_sessions s
            where (:admin or exists(select 1 from account_classes ac where ac.username=:username and ac.class_id=s.class_id))
                and exists(select 1 from team_assessments a where a.session_id=s.id and a.finalized_at is not null)
            order by s.class_id
            """).param("admin",access.admin()).param("username",access.username()).query().listOfRows();
        var reports=new TreeMap<String,byte[]>();
        for (var row:classes) {
            long id=(long)row.get("class_id");
            if (!selection.isEmpty() && !selection.contains(id)) continue;
            long sessionId=(long)row.get("session_id");
            reports.put("class-"+id+".pdf",download(id,sessionId,null,null,null,null,"pdf").getBody());
        }
        if (reports.isEmpty()) throw conflict("出力できる確定済みクラスはありません。");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
            .headers(headers->headers.setContentDisposition(ContentDisposition.attachment().filename("das-class-reports.zip").build()))
            .body(zip(reports));
    }

    private byte[] zip(Map<String,byte[]> entries) throws IOException {
        var buffer=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(buffer,StandardCharsets.UTF_8)) {
            for (var entry:new TreeMap<>(entries).entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return buffer.toByteArray();
    }

    private byte[] serialize(List<List<Object>> rows,List<List<Object>> details,List<List<Object>> teams,
                             Set<String> metadata,List<ReportSections.Table> extra) {
        return json.writeValueAsBytes(Map.of("metadata",metadata,"students",new ReportSections.Table("総合評価",HEADERS,rows),
            "teams",new ReportSections.Table("チーム評価",TEAM_HEADERS,teams),
            "items",new ReportSections.Table("評価明細",DETAIL_HEADERS,details),"analysis",extra));
    }

    private byte[] csv(List<List<Object>> rows) throws IOException {
        var output = new StringWriter();
        output.write('\ufeff');
        try (var printer = new CSVPrinter(output,CSVFormat.DEFAULT)) {
            printer.printRecord(HEADERS);
            for (var row : rows) {
                printer.printRecord(row.stream().map(value -> value instanceof String text && text.stripLeading().matches("(?s)^[=+@-].*")
                    ? "'"+text : value).toList());
            }
        }
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] excel(List<List<Object>> rows,List<List<Object>> details,List<List<Object>> teams,
                         Set<String> metadata,List<ReportSections.Table> extra) throws IOException {
        try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            writeSheet(book,"総合評価",HEADERS,rows);
            writeSheet(book,"評価明細",DETAIL_HEADERS,details);
            if (!teams.isEmpty()) writeSheet(book,"チーム評価",TEAM_HEADERS,teams);
            writeSheet(book,"出力情報",List.of("チーム・アプリ・基準版・確定日時・評価者"),
                metadata.stream().map(entry->List.<Object>of(entry)).toList());
            book.getSheet("出力情報").setColumnWidth(0,90*256);
            for (var table:extra) writeSheet(book,table.title(),table.columns(),table.rows());
            addChart(book,rows.size());
            book.write(bytes);
            return bytes.toByteArray();
        }
    }

    private void writeSheet(XSSFWorkbook book,String title,List<String> headings,List<List<Object>> rows) {
        var sheet = book.createSheet(title);
        var font = book.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        var style = book.createCellStyle();
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        var header = sheet.createRow(0);
        for (int i=0;i<headings.size();i++) {
            var cell = header.createCell(i);
            cell.setCellValue(headings.get(i));
            cell.setCellStyle(style);
            sheet.setColumnWidth(i, (i==headings.size()-1?28:18)*256);
        }
        for (int n=0;n<rows.size();n++) {
            var row = sheet.createRow(n+1);
            var values = rows.get(n);
            for (int i=0;i<values.size();i++) {
                Object value = values.get(i);
                if (value instanceof Number number) row.createCell(i).setCellValue(number.doubleValue());
                else row.createCell(i).setCellValue(value.toString());
            }
        }
        sheet.createFreezePane(0,1);
    }

    private void addChart(XSSFWorkbook book,int count) {
        var source = book.getSheet("総合評価");
        var sheet = book.createSheet("グラフ");
        var drawing = sheet.createDrawingPatriarch();
        var chart = drawing.createChart(drawing.createAnchor(0,0,0,0,1,1,13,22));
        chart.setTitleText("学生別総合得点（100点満点）");
        chart.setTitleOverlay(false);
        var category = chart.createCategoryAxis(AxisPosition.BOTTOM);
        var value = chart.createValueAxis(AxisPosition.LEFT);
        value.setMinimum(0);
        value.setMaximum(100);
        var series = (XDDFBarChartData)chart.createData(ChartTypes.BAR,category,value);
        series.setBarDirection(BarDirection.COL);
        series.addSeries(XDDFDataSourcesFactory.fromStringCellRange(source,new CellRangeAddress(1,count,3,3)),
            XDDFDataSourcesFactory.fromNumericCellRange(source,new CellRangeAddress(1,count,8,8))).setTitle("総合点",null);
        chart.plot(series);
    }

    private byte[] pdf(List<List<Object>> rows,List<List<Object>> details,List<List<Object>> teams,
                       Set<String> metadata,List<ReportSections.Table> extra) {
        StringBuilder markup = new StringBuilder("""
            <!doctype html><html lang="ja"><meta charset="utf-8"><style>
            body{font-family:"Noto Sans CJK JP","Hiragino Sans",sans-serif;color:#182631;font-size:10px}
            h1{font-size:22px;margin:0 0 24px}h2{font-size:14px;margin:28px 0 8px}
            table{width:100%;border-collapse:collapse}tr{break-inside:avoid}
            td,th{border-bottom:1px solid #dbe1e5;padding:8px;text-align:left;overflow-wrap:anywhere}
            th{background:#eaf1f5}.track{width:100%;margin:4px 0 12px;background:#eaf1f5;break-inside:avoid}
            .bar{height:8px;background:#246d63}
            </style><body><h1>DAS 最終評価レポート</h1>
            """);
        metadata.forEach(entry -> markup.append("<p>").append(HtmlUtils.htmlEscape(entry)).append("</p>"));
        if (!teams.isEmpty()) {
            markup.append("<h2>チーム総合</h2>");
            htmlTable(markup,TEAM_HEADERS,teams);
        }
        markup.append("<h2>学生別評価</h2>");
        htmlTable(markup,HEADERS,rows);
        markup.append("<h2>学生別総合得点（100点満点）</h2>");
        for (var row : rows) {
            markup.append("<div>").append(HtmlUtils.htmlEscape(row.get(3).toString())).append("　")
                .append(pdfValue(row.get(8))).append("点</div><div class=track><div class=bar style='width:")
                .append(row.get(8)).append("%'></div></div>");
        }
        if (rows.size()==1) {
            var row=rows.getFirst();
            var ratios=List.of(((Number)row.get(5)).doubleValue()/40,((Number)row.get(6)).doubleValue()/40,((Number)row.get(7)).doubleValue()/20);
            markup.append("<h2>個人総合レーダー</h2>").append(ScoreChart.radar(ratios));
        } else {
            var ratios=new ArrayList<Double>();
            for (int i=5;i<=7;i++) {
                final int index=i;
                double average=rows.stream().mapToDouble(row->((Number)row.get(index)).doubleValue()).average().orElseThrow();
                ratios.add(average/(i==7?20:40));
            }
            markup.append("<h2>対象学生の平均レーダー</h2>").append(ScoreChart.radar(ratios));
        }
        if (rows.stream().map(row->row.get(1)).distinct().count()==1) {
            var categories=new TreeMap<String,LinkedHashMap<String,double[]>>();
            for (var detail:details) {
                String category=(String)detail.get(9);
                String item=(String)detail.get(2);
                var metrics=categories.computeIfAbsent(category,key->new LinkedHashMap<>())
                    .computeIfAbsent(item,key->new double[2]);
                metrics[0]+=((Number)detail.get(5)).doubleValue();
                metrics[1]+=((Number)detail.get(3)).doubleValue();
            }
            for (var section:categories.entrySet()) {
                String title=switch(section.getKey()) {
                    case "TEAM" -> "チーム全体評価";
                    case "INDIVIDUAL" -> "個人開発評価";
                    default -> section.getKey()+"役職評価";
                };
                markup.append("<section style='break-inside:avoid'><h2>").append(HtmlUtils.htmlEscape(title)).append("</h2>")
                    .append(ScoreChart.radar(new ArrayList<>(section.getValue().keySet()),
                        section.getValue().values().stream().map(points->points[0]/points[1]).toList())).append("</section>");
            }
        }
        markup.append("<h2>評価明細</h2>");
        htmlTable(markup,DETAIL_HEADERS,details);
        for (var table:extra) {
            if (table.rows().isEmpty()) continue;
            markup.append("<h2>").append(HtmlUtils.htmlEscape(table.title())).append("</h2>");
            htmlTable(markup,table.columns(),table.rows());
        }
        return render(markup.append("</body></html>").toString(),false);
    }

    private byte[] render(String markup,boolean image) {
        try (var playwright = Playwright.create()) {
            var options = new BrowserType.LaunchOptions().setHeadless(true);
            if (!chromium.isBlank()) options.setExecutablePath(Path.of(chromium));
            try (var browser = playwright.chromium().launch(options)) {
                var page = browser.newPage();
                page.setContent(markup);
                if (image) return page.locator("svg").screenshot();
                return page.pdf(new Page.PdfOptions().setFormat("A4").setPrintBackground(true)
                    .setMargin(new com.microsoft.playwright.options.Margin().setTop("15mm").setBottom("15mm")
                        .setLeft("12mm").setRight("12mm")));
            }
        } catch (PlaywrightException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "帳票出力用Chromiumを起動できません。");
        }
    }

    private void htmlTable(StringBuilder html,List<String> headings,List<List<Object>> rows) {
        html.append("<table><thead><tr>");
        headings.forEach(heading -> html.append("<th>").append(HtmlUtils.htmlEscape(heading)).append("</th>"));
        html.append("</tr></thead><tbody>");
        for (var row : rows) {
            html.append("<tr>");
            row.forEach(value -> html.append("<td>").append(HtmlUtils.htmlEscape(pdfValue(value))).append("</td>"));
            html.append("</tr>");
        }
        html.append("</tbody></table>");
    }

    private static String pdfValue(Object value) {
        return value instanceof BigDecimal decimal && decimal.scale()>2
            ? decimal.setScale(2,RoundingMode.HALF_UP).toPlainString() : value.toString();
    }
}
