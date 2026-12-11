package com.das.assessment;

import java.util.*;
import java.math.BigDecimal;
import com.das.spreadsheet.ExcelRows;
import org.springframework.web.multipart.MultipartFile;

final class AssessmentExcel {
    private static final Map<String,List<String>> HEADERS=Map.ofEntries(
        Map.entry("item",List.of("評価項目ID","項目ID","評価項目","項目","itemCode")),
        Map.entry("team",List.of("チーム","チーム名","team")),
        Map.entry("role",List.of("役職","役職コード","評価区分","role")),
        Map.entry("studentId",List.of("学生ID","studentId")),
        Map.entry("student",List.of("学籍番号","学生番号","学生","氏名","メンバー","studentNumber")),
        Map.entry("grade",List.of("評価","講師評価","評価段階","判定","grade")),
        Map.entry("evidenceId",List.of("評価証拠ID","根拠ID","evidenceId")),
        Map.entry("evidenceName",List.of("評価証拠名","根拠名","根拠","評価根拠")),
        Map.entry("comment",List.of("判断理由","評価理由","講師コメント","コメント","comment")),
        Map.entry("substitute",List.of("置き換え活動","代替活動","substituteActivity")),
        Map.entry("template",List.of("DASテンプレート版")),
        Map.entry("session",List.of("評価セッションID")),
        Map.entry("teamId",List.of("チームID"))
    );

    record EvidenceOption(long id,String title) {}
    record Issue(String location,String message) {}
    record Imported(AssessmentService.Change change,BigDecimal points,String location) {}
    record Preview(List<Imported> marks,List<Issue> issues,int skipped,int blank) {}
    private record MarkKey(long student,String item) {}

    private AssessmentExcel() {}

    static Preview preview(MultipartFile file,AssessmentService.View view,List<EvidenceOption> evidence) {
        var rows=ExcelRows.read(file,HEADERS,Set.of("item","grade"),"評価明細");
        var marks=new ArrayList<Imported>();
        var issues=new ArrayList<Issue>();
        var duplicate=new HashSet<MarkKey>();
        int skipped=0;
        int blank=0;
        for (var row:rows) {
            boolean template=!row.get("template").isEmpty();
            if (template && (!AssessmentTemplate.VERSION.equals(row.get("template")) ||
                    !Long.toString(view.sessionId()).equals(row.get("session")) || !Long.toString(view.teamId()).equals(row.get("teamId")))) {
                return new Preview(List.of(),List.of(new Issue(row.location(),"この評価セッション・チーム用のテンプレートをダウンロードしてください。")),0,0);
            }
            if (!template && !row.get("team").isEmpty() && !row.get("team").equals(view.teamName())) {
                skipped++;
                continue;
            }
            if (template && List.of("grade","evidenceId","evidenceName","comment","substitute").stream().allMatch(key->row.get(key).isEmpty())) {
                blank++;
                continue;
            }
            try {
                var change=convert(row,view,evidence);
                if (!duplicate.add(new MarkKey(change.studentKey(),change.itemCode()))) {
                    throw new IllegalArgumentException("同じ学生・評価項目が重複しています。");
                }
                int maximum=view.items().stream().filter(item->item.code().equals(change.itemCode())).findFirst().orElseThrow().points();
                marks.add(new Imported(change,change.grade()==null?null:change.grade().points(maximum),row.location()));
            } catch (IllegalArgumentException error) {
                issues.add(new Issue(row.location(),error.getMessage()));
            }
        }
        return new Preview(marks,issues,skipped,blank);
    }

    private static AssessmentService.Change convert(ExcelRows.Row row,AssessmentService.View view,List<EvidenceOption> evidence) {
        String id=row.get("item");
        String category=category(row.get("role"));
        var candidates=view.items().stream().filter(item -> same(id,item.code()) || same(id,item.name()))
            .filter(item -> category.isEmpty() || item.category().equals(category)).toList();
        var item=one(candidates,"評価項目が一致しません。評価項目IDまたは評価区分を確認してください。");
        long target=0;
        if (item.category().equals("TEAM")) {
            if (!(row.get("studentId").isEmpty() || row.get("studentId").equals("0")) || !row.get("student").isEmpty()) {
                throw new IllegalArgumentException("チーム共通の項目では学生欄を空欄にしてください。");
            }
        } else {
            var candidatesByStudent=view.members().stream().filter(member -> matchesMember(member,row))
                .filter(member -> item.category().equals("INDIVIDUAL") || member.roles().contains(item.category())).toList();
            target=one(candidatesByStudent,"担当学生を特定できません。学籍番号と担当役職を確認してください。").id();
        }
        String reason=row.get("comment");
        String substitute=row.get("substitute");
        if (reason.length()>4000 || substitute.length()>2000) {
            throw new IllegalArgumentException("判断理由は4,000文字、置き換え活動は2,000文字以内にしてください。");
        }
        if (!substitute.isEmpty() && (view.members().size()!=1 || target==0)) {
            throw new IllegalArgumentException("置き換え活動は個人開発の個別項目に指定してください。");
        }
        Long proof=null;
        String evidenceId=row.get("evidenceId"),evidenceName=row.get("evidenceName");
        if (!evidenceId.isEmpty() || !evidenceName.isEmpty()) {
            proof=one(evidence.stream().filter(option -> (evidenceId.isEmpty() || evidenceId.equals(Long.toString(option.id()))
                    || !row.get("template").equals(AssessmentTemplate.VERSION) && same(evidenceId,option.title()))
                && (evidenceName.isEmpty() || same(evidenceName,option.title()) || evidenceName.equals(Long.toString(option.id())))).toList(),
                "このチームの評価証拠を特定できません。評価証拠IDまたは名称を確認してください。").id();
        }
        if (row.get("grade").isEmpty()) throw new IllegalArgumentException("評価段階が空欄です。未評価にする場合は「未評価」と入力してください。");
        return new AssessmentService.Change(target,item.code(),grade(row.get("grade")),proof,reason,
            substitute.isEmpty()?null:substitute);
    }

    private static boolean matchesMember(AssessmentService.Member member,ExcelRows.Row row) {
        String id=row.get("studentId");
        String name=row.get("student");
        return (id.isEmpty() || id.equals(Long.toString(member.id())))
            && (name.isEmpty() || same(name,member.number()) || same(name,member.name()));
    }

    private static Scoring.Grade grade(String value) {
        String normalized=ExcelRows.key(value).toUpperCase(Locale.ROOT);
        if (normalized.equals("未評価") || normalized.equals("UNRATED")) return null;
        if (Set.of("未実施","未実施·0%","NOT_DONE","0%").contains(normalized)) return Scoring.Grade.NOT_DONE;
        String code=normalized.split("[·:：/]",2)[0];
        try { return Scoring.Grade.valueOf(code); }
        catch (IllegalArgumentException error) { throw new IllegalArgumentException("評価はS、A、B、C、D、未実施、未評価のいずれかを指定してください。"); }
    }

    private static String category(String value) {
        return switch (ExcelRows.key(value)) {
            case "" -> "";
            case "チーム全体評価","チーム評価","チーム","team" -> "TEAM";
            case "個人開発評価","個人評価","個人","individual" -> "INDIVIDUAL";
            case "プロジェクトリーダー","pl" -> "PL";
            case "テクニカルリーダー","tl" -> "TL";
            case "ドキュメントリーダー","dl" -> "DL";
            case "データベースリーダー","dbl" -> "DBL";
            case "テストリーダー","qal" -> "QAL";
            default -> throw new IllegalArgumentException("評価区分または役職を確認してください。");
        };
    }

    private static boolean same(String left,String right) { return ExcelRows.key(left).equals(ExcelRows.key(right)); }

    private static <T> T one(List<T> options,String error) {
        if (options.size()!=1) throw new IllegalArgumentException(error);
        return options.getFirst();
    }
}
