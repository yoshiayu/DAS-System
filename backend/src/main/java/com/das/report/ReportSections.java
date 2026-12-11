package com.das.report;

import com.das.assessment.AssessmentService;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.*;

@Service
class ReportSections {
    private final JdbcClient db;
    private final ObjectMapper json;
    ReportSections(JdbcClient db,ObjectMapper json) {
        this.db=db;
        this.json=json;
    }

    record Table(String title,List<String> columns,List<List<Object>> rows) {}

    List<Table> classSummary(long classId,List<AssessmentService.View> views) {
        long students=db.sql("select count(*) from students where class_id=? and active").param(classId).query(Long.class).single();
        long teams=db.sql("select count(*) from teams where class_id=?").param(classId).query(Long.class).single();
        var individuals=views.stream().flatMap(view->view.result().individuals().stream()).toList();
        var counts=individuals.stream().collect(Collectors.groupingBy(AssessmentService.Individual::rank,Collectors.counting()));
        var overview=new ArrayList<List<Object>>(List.of(List.of("在籍学生数",students),List.of("登録チーム数",teams),
            List.of("確定済み学生数",individuals.size()),List.of("確定済みチーム数",views.size()),
            List.of("確定済み学生の総合平均",individuals.stream().mapToDouble(row->row.total().doubleValue()).average().orElseThrow()),
            List.of("個人開発評価の平均",individuals.stream().mapToDouble(row->row.individualPoints().doubleValue()).average().orElseThrow())));
        for (String rank:List.of("S","A","B","C","D")) overview.add(List.of(rank+"判定の人数",counts.getOrDefault(rank,0L)));

        var byItem=new HashMap<String,ItemOutcome>();
        var roles=new TreeMap<String,DoubleSummaryStatistics>();
        for (var view:views) {
            var items=view.items().stream().collect(Collectors.toMap(AssessmentService.Item::code,item->item));
            var roleTotals=new HashMap<String,Double>();
            for (var mark:view.marks()) {
                var item=items.get(mark.itemCode());
                double points=mark.points().doubleValue();
                double ratio=points/item.points();
                var outcome=byItem.computeIfAbsent(item.code(),key->new ItemOutcome(item));
                outcome.scores.accept(ratio);
                if (ratio<0.6) outcome.belowThreshold++;
                if (Set.of("PL","TL","DL","DBL","QAL").contains(item.category())) {
                    roleTotals.merge(item.category(),points,Double::sum);
                }
            }
            roleTotals.forEach((role,points)->roles.computeIfAbsent(role,key->new DoubleSummaryStatistics()).accept(points));
        }
        var roleRows=roles.entrySet().stream().map(entry->List.<Object>of(entry.getKey(),entry.getValue().getCount(),entry.getValue().getAverage())).toList();
        var gaps=byItem.values().stream().filter(item->item.belowThreshold>=2)
            .sorted(Comparator.comparingDouble((ItemOutcome item)->item.scores.getAverage()).thenComparing(item->item.item.code()))
            .map(item->List.<Object>of(item.item.code(),item.item.name(),item.belowThreshold,item.scores.getCount(),
                Math.round(item.scores.getAverage()*1000)/10.0,
                "次年度の中間レビューに「"+item.item.name()+"」を追加し、成果物と評価の根拠を講師と確認する。")).toList();
        return List.of(new Table("クラス集計",List.of("指標","値"),overview),
            new Table("クラス役職別平均",List.of("役職","確定件数","平均点"),roleRows),
            new Table("共通の不足と教育改善案",List.of("評価項目ID","評価項目","得点率60％未満の件数","評価件数","平均得点率（％）","次年度の改善案"),gaps));
    }

    private static final class ItemOutcome {
        final AssessmentService.Item item;
        final DoubleSummaryStatistics scores=new DoubleSummaryStatistics();
        long belowThreshold;

        ItemOutcome(AssessmentService.Item item) { this.item=item; }
    }

    List<Table> build(List<AssessmentService.View> views,List<List<Object>> students,List<List<Object>> details,boolean includeTeamNotes,String selectedRole) {
        var repositories=new ArrayList<List<Object>>();
        var languages=new ArrayList<List<Object>>();
        var technologies=new ArrayList<List<Object>>();
        var deliverables=new ArrayList<List<Object>>();
        var evidence=new ArrayList<List<Object>>();
        var narratives=new ArrayList<List<Object>>();
        var roleScores=new ArrayList<List<Object>>();
        var quality=new ArrayList<List<Object>>();
        var database=new ArrayList<List<Object>>();
        var tests=new ArrayList<List<Object>>();
        var workflows=new ArrayList<List<Object>>();
        for (var view:views) {
            var numbers=students.stream().filter(row->row.get(1).equals(view.teamName())).map(row->(String)row.get(2)).toList();
            var people=new LinkedHashMap<Long,String>();
            for (var member:view.members()) {
                if (!numbers.contains(member.number())) continue;
                people.put(member.id(),member.name());
                for (String role:member.roles()) {
                    if (selectedRole!=null && !selectedRole.equals(role)) continue;
                    var codes=view.items().stream().filter(item->item.category().equals(role)).map(AssessmentService.Item::code).toList();
                    var score=com.das.assessment.Scoring.sum(view.marks().stream().filter(mark->mark.studentKey()==member.id() &&
                        codes.contains(mark.itemCode())).map(AssessmentService.Mark::points).toList());
                    roleScores.add(List.of(view.teamName(),member.name(),role,score));
                }
            }
            if (includeTeamNotes) people.put(0L,"チーム総評");
            db.sql("""
                select student_key,strengths,improvements,learning_plan,instructor_summary
                from evaluation_notes where session_id=? and team_id=? order by student_key
                """).params(view.sessionId(),view.teamId()).query().listOfRows().forEach(row->{
                    Long subject=(Long)row.get("student_key");
                    if (people.containsKey(subject)) narratives.add(List.of(view.teamName(),people.get(subject),
                        row.get("strengths"),row.get("improvements"),row.get("learning_plan"),row.get("instructor_summary")));
                });
            for (var job:db.sql("""
                select j.id,j.kind,j.result::text result,r.owner||'/'||r.repo repository,
                    to_char(j.completed_at at time zone 'Asia/Tokyo','YYYY-MM-DD HH24:MI:SS') captured
                from team_assessments a join jobs j on j.id=any(a.analysis_job_ids)
                    join repositories r on r.id=j.repository_id and r.team_id=a.team_id
                where a.session_id=? and a.team_id=? order by j.id
                """).params(view.sessionId(),view.teamId()).query().listOfRows()) {
                JsonNode result=json.readTree((String)job.get("result"));
                if ("GITHUB".equals(job.get("kind"))) {
                    var period=result.path("period");
                    repositories.add(List.of(view.teamName(),job.get("repository"),job.get("id"),job.get("captured"),
                        period.path("from").asString("指定なし")+" ～ "+period.path("to").asString("指定なし"),
                        result.path("issues").size(),result.path("commits").size(),result.path("pullRequests").size(),
                        result.path("reviews").size(),result.path("partial").asBoolean()?"一部取得":"取得済み"));
                    var actions=result.path("workflows");
                    if (actions.isObject() && actions.path("rows").isEmpty()) workflows.add(List.of(view.teamName(),job.get("id"),
                        "—","—","—","—",actions.path("status").asString(""),"—","—"));
                    for (var run:actions.path("rows")) workflows.add(List.of(view.teamName(),job.get("id"),run.path("name").asString(""),
                        run.path("ref").asString(""),run.path("sha").asString(""),run.path("createdAt").asString(""),
                        run.path("status").asString(""),run.path("conclusion").asString(""),run.path("url").asString("")));
                } else {
                    for (var finding:result.path("javaQuality").path("findings")) {
                        quality.add(List.of(view.teamName(),job.get("repository"),job.get("id"),finding.path("engine").asString(""),
                            finding.path("path").asString(""),finding.path("line").asInt(),finding.path("rule").asString(""),finding.path("message").asString("")));
                    }
                    for (var file:result.path("schema")) {
                        var ddl=file.path("ddl");
                        database.add(List.of(view.teamName(),job.get("id"),file.path("path").asString(""),ddl.path("tableDefinitions").asInt(),
                            ddl.path("primaryKeys").asInt(),ddl.path("foreignKeys").asInt(),ddl.path("uniqueConstraints").asInt(),ddl.path("notNullConstraints").asInt()));
                    }
                    for (var file:result.path("testResults")) {
                        var coverage=file.path("counters").path("LINE");
                        tests.add(List.of(view.teamName(),job.get("id"),file.path("path").asString(""),file.path("type").asString(""),
                            file.path("tests").asString("—"),file.path("passed").asString("—"),file.path("failures").asString("—"),
                            file.path("errors").asString("—"),file.path("skipped").asString("—"),coverage.isMissingNode()?"—":
                                coverage.path("covered").asInt()+" / "+(coverage.path("covered").asInt()+coverage.path("missed").asInt())));
                    }
                    result.path("languages").properties().forEach(entry -> {
                        var metric=entry.getValue();
                        languages.add(List.of(view.teamName(),job.get("repository"),job.get("id"),job.get("captured"),entry.getKey(),
                            metric.path("files").asInt(),metric.path("codeLines").asInt(),metric.path("added").asInt(),metric.path("deleted").asInt()));
                    });
                    result.path("technologyUse").properties().forEach(entry->{
                        for (var signal:entry.getValue()) technologies.add(List.of(view.teamName(),job.get("repository"),job.get("id"),
                            job.get("captured"),entry.getKey(),signal.path("state").asString(""),signal.path("path").asString("")));
                    });
                    if (result.path("technologyUse").isMissingNode()) result.path("technologies").properties().forEach(entry->{
                        for (var file:entry.getValue()) technologies.add(List.of(view.teamName(),job.get("repository"),job.get("id"),
                            job.get("captured"),entry.getKey(),"DECLARED",file.asString("")));
                    });
                }
            }
            db.sql("""
                select category,title,coalesce(to_char(submitted_at at time zone 'Asia/Tokyo','YYYY-MM-DD HH24:MI:SS'),'') submitted
                from deliverables where team_id=? order by category
                """).param(view.teamId()).query().listOfRows().forEach(row->deliverables.add(List.of(view.teamName(),
                    row.get("category"),row.get("title"),row.get("submitted"))));
            List<Long> ids=details.stream().filter(row->row.get(0).equals(view.teamName())).filter(row->!row.get(6).toString().isEmpty()).map(row->Long.valueOf(row.get(6).toString()))
                .distinct().toList();
            if (!ids.isEmpty()) db.sql("""
                select id,title,coalesce(source_url,'') url from assessment_evidence_catalog where team_id=:team and id in (:ids) order by id
                """).param("team",view.teamId()).param("ids",ids).query().listOfRows()
                .forEach(row->evidence.add(List.of(view.teamName(),row.get("id"),row.get("title"),row.get("url"))));
        }
        return List.of(new Table("講師所見",List.of("チーム","対象","強み","改善項目","学習提案","講師総評"),narratives),
            new Table("役職別評価",List.of("チーム","学生","役職","確定点"),roleScores),
            new Table("GitHub分析",List.of("チーム","リポジトリ","分析ID","取得日時（JST）","期間（JST）","Issue","Commit","PR","Review","取得状態"),repositories),
            new Table("GitHub Actions",List.of("チーム","分析ID","ワークフロー","ブランチ","コミット","実行日時（UTC）","状態","結果","参照URL"),workflows),
            new Table("言語使用量",List.of("チーム","リポジトリ","分析ID","取得日時（JST）","言語","ファイル数","コード行数","追加行","削除行"),languages),
            new Table("技術使用状況",List.of("チーム","リポジトリ","分析ID","取得日時（JST）","技術","根拠区分","ファイル"),technologies),
            new Table("静的解析の確認候補",List.of("チーム","リポジトリ","分析ID","ツール","ファイル","行","ルール","内容"),quality),
            new Table("DB設計分析",List.of("チーム","分析ID","ファイル","テーブル","主キー","外部キー","UNIQUE","NOT NULL"),database),
            new Table("テスト結果の記録",List.of("チーム","分析ID","ファイル","形式","件数","成功","失敗","エラー","保留","行カバレッジ"),tests),
            new Table("提出物確認",List.of("チーム","区分","資料名","提出日時（JST）"),deliverables),
            new Table("評価証拠",List.of("チーム","評価証拠ID","資料名","参照URL"),evidence));
    }
}
