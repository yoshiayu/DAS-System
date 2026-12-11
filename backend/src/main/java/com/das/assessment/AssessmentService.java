package com.das.assessment;

import static com.das.ApiErrors.*;
import java.math.BigDecimal;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class AssessmentService {
    public record Item(String code, String category, String name, String description, int points, int position, int sourcePage) {}
    public record Mark(long studentKey, String itemCode, Scoring.Grade grade, Long evidenceId, String comment,
                       String substituteActivity, BigDecimal points, String updatedBy) {}
    public record Member(long id, String name, String number, List<String> roles) {}
    public record Individual(long studentId, String name, String number, List<String> roles,
                             BigDecimal teamPoints, BigDecimal rolePoints, BigDecimal individualPoints,
                             BigDecimal total, String rank) {}
    public record Result(List<Individual> individuals, Scoring.Summary summary, int gradedItems, int requiredItems) {}
    public record View(long sessionId, long teamId, String teamName, String className, String rubricId, String phase,
                       int revision, boolean finalized, List<Item> items, List<Member> members, List<Mark> marks, Result result,String yeasVersion) {
        View(long sessionId,long teamId,String teamName,String className,String rubricId,String phase,int revision,
             boolean finalized,List<Item> items,List<Member> members,List<Mark> marks,Result result) {
            this(sessionId,teamId,teamName,className,rubricId,phase,revision,finalized,items,members,marks,result,null);
        }
    }
    public record Change(@PositiveOrZero long studentKey, @NotBlank String itemCode, Scoring.Grade grade,
        @Positive Long evidenceId, @Size(max=4000) String comment, @Size(max=2000) String substituteActivity) {}
    public record Draft(@Positive long sessionId, @Positive long teamId, @PositiveOrZero int revision,
                        @NotEmpty @Size(max=120) List<@Valid Change> marks) {}
    public record Transition(@Positive long sessionId, @Positive long teamId, @PositiveOrZero int revision,
                             @Size(max=4000) String reason) {}
    private record Session(String rubric, String phase, String teamName, String className, long classId, int format, String yeasVersion) {}
    private record Key(long student, String item) {}

    private final JdbcClient db;
    private final Access access;
    private final ObjectMapper json;
    AssessmentService(JdbcClient db, Access access, ObjectMapper json) {
        this.db = db;
        this.access = access;
        this.json = json;
    }

    public List<Item> rubric(String id) {
        return db.sql("""
            select code,category,name,description,points,position,source_page from rubric_items where rubric_id=?
            order by case category when 'TEAM' then 0 when 'PL' then 1 when 'TL' then 2
                when 'DL' then 3 when 'DBL' then 4 when 'QAL' then 5 else 6 end, position
            """).param(id).query((rs,n) -> new Item(rs.getString(1),rs.getString(2),rs.getString(3),
                rs.getString(4),rs.getInt(5),rs.getInt(6),rs.getInt(7))).list();
    }

    private Session session(long sessionId, long teamId) {
        access.requireTeam(teamId);
        return db.sql("""
            select e.rubric_id,e.phase,t.name,c.name,t.class_id,t.format,e.yeas_version from evaluation_sessions e
            join teams t on t.class_id=e.class_id join classes c on c.id=t.class_id where e.id=? and t.id=?
            """).params(sessionId,teamId).query((rs,n) -> new Session(rs.getString(1),rs.getString(2),rs.getString(3),
                rs.getString(4),rs.getLong(5),rs.getInt(6),rs.getString(7))).optional()
            .orElseThrow(() -> missing("評価セッションが見つかりません。"));
    }

    private List<Member> members(long teamId) {
        return db.sql("""
            select s.id,s.name,s.student_number,array_agg(a.role_code order by a.role_code)
            from team_members m join students s on s.id=m.student_id
            join role_assignments a on a.team_id=m.team_id and a.student_id=m.student_id
            where m.team_id=? group by s.id order by s.student_number
            """).param(teamId).query((rs,n) -> new Member(rs.getLong(1),rs.getString(2),rs.getString(3),
                List.of((String[]) rs.getArray(4).getArray()))).list();
    }

    public View view(long sessionId, long teamId) {
        return view(sessionId, teamId, session(sessionId, teamId));
    }

    private View view(long sessionId, long teamId, Session session) {
        var state = db.sql("select revision,snapshot::text snapshot from team_assessments where session_id=? and team_id=?")
            .params(sessionId,teamId).query().listOfRows().stream().findFirst().orElse(Map.of("revision",0));
        if (state.get("snapshot") instanceof String snapshot) return json.readValue(snapshot, View.class);
        var items = rubric(session.rubric());
        var members = members(teamId);
        var marks = db.sql("""
            select a.student_key,a.item_code,a.grade,a.evidence_id,a.comment,a.substitute_activity,r.points,a.updated_by
            from assessment_items a join rubric_items r on r.rubric_id=a.rubric_id and r.code=a.item_code
            where a.session_id=? and a.team_id=? order by a.student_key,a.item_code
            """).params(sessionId,teamId).query((rs,n) -> {
                var grade = Scoring.Grade.valueOf(rs.getString(3));
                return new Mark(rs.getLong(1),rs.getString(2),grade,rs.getObject(4,Long.class),rs.getString(5),rs.getString(6),
                    grade.points(rs.getInt(7)),rs.getString(8));
            }).list();
        return new View(sessionId,teamId,session.teamName(),session.className(),session.rubric(),session.phase(),
            (int) state.get("revision"), false, items, members, marks, calculate(items,members,marks),session.yeasVersion());
    }

    private Map<Key,Item> expected(List<Item> items, List<Member> members) {
        var result = new HashMap<Key,Item>();
        for (Item item : items) {
            if (item.category().equals("TEAM")) {
                result.put(new Key(0,item.code()),item);
            } else {
                for (Member member : members) {
                    if (appliesToMember(item,member)) {
                        result.put(new Key(member.id(),item.code()),item);
                    }
                }
            }
        }
        return result;
    }

    static boolean appliesToMember(Item item,Member member) {
        return item.category().equals("INDIVIDUAL") || member.roles().contains(item.category());
    }

    private Result calculate(List<Item> items, List<Member> members, List<Mark> marks) {
        Map<Key,Item> expected = expected(items,members);
        Map<Key,Mark> recorded = new HashMap<>();
        for (Mark mark : marks) recorded.put(new Key(mark.studentKey(),mark.itemCode()),mark);
        BigDecimal common = categoryTotal(expected,recorded,0,"TEAM");
        List<Individual> people = new ArrayList<>();
        List<BigDecimal> exactTotals = new ArrayList<>();
        int scale=Scoring.ROLE_SCORE_SCALE;
        for (Member member : members) {
            BigDecimal personal = categoryTotal(expected,recorded,member.id(),"INDIVIDUAL");
            var roleTotals = member.roles().stream().map(role -> categoryTotal(expected,recorded,member.id(),role)).toList();
            BigDecimal role = roleTotals.isEmpty() || roleTotals.stream().anyMatch(Objects::isNull) ? null : Scoring.roleAverage(roleTotals);
            BigDecimal total = common == null || personal == null || role == null ? null : common.add(role).add(personal);
            String rank=null;
            if (total!=null) {
                BigDecimal exact=common.add(personal).multiply(BigDecimal.valueOf(scale))
                    .add(Scoring.sum(roleTotals).multiply(BigDecimal.valueOf(scale/roleTotals.size())));
                exactTotals.add(exact);
                rank=Scoring.rank(exact,scale);
            }
            people.add(new Individual(member.id(),member.name(),member.number(),member.roles(),common,role,personal,total,rank));
        }
        boolean complete = !people.isEmpty() && exactTotals.size()==people.size();
        return new Result(people, complete ? Scoring.summarize(exactTotals,scale) : null,
            recorded.size(),expected.size());
    }

    private BigDecimal categoryTotal(Map<Key,Item> expected, Map<Key,Mark> recorded, long student, String category) {
        var matching = expected.entrySet().stream()
            .filter(row -> row.getKey().student() == student && row.getValue().category().equals(category)).toList();
        if (matching.isEmpty() || matching.stream().anyMatch(row -> !recorded.containsKey(row.getKey()))) return null;
        return Scoring.sum(matching.stream().map(row -> recorded.get(row.getKey()).points()).toList());
    }

    private void lock(long sessionId, long teamId, int revision, Session session, boolean finalized) {
        if (!session.phase().equals("FINAL")) throw conflict("最終審査開始後に評価を入力できます。");
        db.sql("select id from teams where id=? for update").param(teamId).query(Long.class).single();
        if (!finalized) {
            db.sql("insert into team_assessments(session_id,team_id,class_id) values (?,?,?) on conflict do nothing")
                .params(sessionId,teamId,session.classId()).update();
        }
        var state = db.sql("select revision, finalized_at from team_assessments where session_id=? and team_id=? for update")
            .params(sessionId,teamId).query().listOfRows().stream().findFirst().orElseThrow(() -> conflict("評価がありません。"));
        if ((int)state.get("revision") != revision || (state.get("finalized_at") != null) != finalized) {
            throw conflict("評価状態が変更されました。再読込してから操作してください。");
        }
    }

    public BigDecimal preview(long sessionId,long teamId,long studentKey,String itemCode,Scoring.Grade grade) {
        Session session = session(sessionId,teamId);
        if (!session.phase().equals("FINAL")) throw conflict("最終審査開始後に評価を入力できます。");
        Item item = expected(rubric(session.rubric()),members(teamId)).get(new Key(studentKey,itemCode));
        if (item == null) throw invalid("対象外の評価項目です。");
        return grade.points(item.points());
    }

    @Transactional
    public View save(Draft draft) {
        Session session = session(draft.sessionId(),draft.teamId());
        lock(draft.sessionId(),draft.teamId(),draft.revision(),session,false);
        View before = view(draft.sessionId(),draft.teamId(),session);
        var expected = expected(before.items(),before.members());
        var distinct = new HashSet<Key>();
        for (Change change : draft.marks()) {
            var key = new Key(change.studentKey(),change.itemCode());
            if (!expected.containsKey(key) || !distinct.add(key)) throw invalid("対象外または重複した評価項目です。");
            saveMark(draft,session,change);
        }
        db.sql("update team_assessments set revision=revision+1,updated_at=now() where session_id=? and team_id=?")
            .params(draft.sessionId(),draft.teamId()).update();
        View after = view(draft.sessionId(),draft.teamId(),session);
        List<Mark> oldMarks = before.marks().stream().filter(mark -> distinct.contains(new Key(mark.studentKey(),mark.itemCode()))).toList();
        List<Mark> newMarks = after.marks().stream().filter(mark -> distinct.contains(new Key(mark.studentKey(),mark.itemCode()))).toList();
        access.audit(session.classId(),"ASSESSMENT_DRAFT",Long.toString(draft.teamId()),
            json.writeValueAsString(Map.of("before",oldMarks,"after",newMarks,"revision",after.revision())));
        return after;
    }

    private void saveMark(Draft draft, Session session, Change change) {
        if (change.grade() == null) {
            db.sql("delete from assessment_items where session_id=? and team_id=? and student_key=? and item_code=?")
                .params(draft.sessionId(),draft.teamId(),change.studentKey(),change.itemCode()).update();
            return;
        }
        if (change.comment() == null || change.comment().isBlank()) {
            throw invalid("採点する項目には判断理由を入力してください。");
        }
        if (change.substituteActivity() != null && (session.format() != 1 || change.studentKey() == 0)) {
            throw invalid("活動の置き換えは個人開発の個別項目に入力してください。");
        }
        db.sql("""
            insert into assessment_items(session_id,team_id,rubric_id,student_key,item_code,grade,evidence_id,
                comment,substitute_activity,updated_by) values (?,?,?,?,?,?,?,?,?,?)
            on conflict(session_id,team_id,student_key,item_code) do update set grade=excluded.grade,
                evidence_id=excluded.evidence_id,comment=excluded.comment,substitute_activity=excluded.substitute_activity,
                updated_by=excluded.updated_by,updated_at=now()
            """).params(draft.sessionId(),draft.teamId(),session.rubric(),change.studentKey(),change.itemCode(),
                change.grade().name(),change.evidenceId(),change.comment().strip(),change.substituteActivity(),
                access.username()).update();
    }

    public record Narrative(@NotNull @Size(max=2000) String strengths,@NotNull @Size(max=2000) String improvements,
                            @NotNull @Size(max=2000) String learningPlan,@NotNull @Size(max=4000) String instructorSummary) {}

    Narrative narrative(long sessionId,long teamId,long studentKey) {
        session(sessionId,teamId);
        requireNarrativeTarget(teamId,studentKey);
        return db.sql("select strengths,improvements,learning_plan,instructor_summary from evaluation_notes where session_id=? and team_id=? and student_key=?")
            .params(sessionId,teamId,studentKey).query((rs,n)->new Narrative(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4)))
            .optional().orElse(new Narrative("","","",""));
    }

    @Transactional
    public void saveNarrative(long sessionId,long teamId,long studentKey,Narrative narrative) {
        Session session=session(sessionId,teamId);
        db.sql("select id from teams where id=? for update").param(teamId).query(Long.class).single();
        requireNarrativeTarget(teamId,studentKey);
        if (!session.phase().equals("FINAL") || db.sql("""
            select exists(select 1 from team_assessments where team_id=? and session_id=? and finalized_at is not null)
            """).params(teamId,sessionId).query(Boolean.class).single()) {
            throw conflict("最終審査の未確定評価で講師所見を保存できます。");
        }
        db.sql("""
            insert into evaluation_notes(session_id,team_id,student_key,strengths,improvements,learning_plan,instructor_summary,updated_by)
            values (?,?,?,?,?,?,?,?) on conflict(session_id,team_id,student_key) do update set
                strengths=excluded.strengths,improvements=excluded.improvements,learning_plan=excluded.learning_plan,
                instructor_summary=excluded.instructor_summary,updated_by=excluded.updated_by,updated_at=now()
            """).params(sessionId,teamId,studentKey,narrative.strengths().strip(),narrative.improvements().strip(),
                narrative.learningPlan().strip(),narrative.instructorSummary().strip(),access.username()).update();
        access.audit(session.classId(),"EVALUATION_NARRATIVE_UPDATED",teamId+":"+studentKey);
    }

    private void requireNarrativeTarget(long teamId,long studentKey) {
        if (studentKey!=0 && !db.sql("select exists(select 1 from team_members where team_id=? and student_id=?)")
            .params(teamId,studentKey).query(Boolean.class).single()) throw invalid("対象チームの学生を指定してください。");
    }

    @Transactional
    public View finalizeAssessment(Transition input) {
        Session session = session(input.sessionId(),input.teamId());
        lock(input.sessionId(),input.teamId(),input.revision(),session,false);
        View before = view(input.sessionId(),input.teamId(),session);
        if (before.result().summary() == null || before.members().size() != session.format()
            || before.result().gradedItems() != before.result().requiredItems()) {
            throw conflict("必須評価項目とチーム編成を確認してください。");
        }
        View snapshot = new View(before.sessionId(),before.teamId(),before.teamName(),before.className(),
            before.rubricId(),before.phase(),before.revision()+1,true,before.items(),before.members(),before.marks(),before.result(),before.yeasVersion());
        String snapshotJson = json.writeValueAsString(snapshot);
        db.sql("""
            update team_assessments a set revision=revision+1,finalized_at=now(),finalized_by=?,snapshot=?::jsonb,
                analysis_job_ids=array(select distinct on(j.repository_id,j.kind) j.id
                    from jobs j join repositories r on r.id=j.repository_id
                    where r.team_id=a.team_id and j.status='SUCCEEDED'
                    order by j.repository_id,j.kind,j.id desc)
            where session_id=? and team_id=?
            """).params(access.username(),snapshotJson,input.sessionId(),input.teamId()).update();
        access.audit(session.classId(),"ASSESSMENT_FINALIZED",Long.toString(input.teamId()),snapshotJson);
        return snapshot;
    }

    @Transactional
    public View reopen(Transition input) {
        if (input.reason() == null || input.reason().isBlank()) throw invalid("評価を再開する理由を入力してください。");
        Session session = session(input.sessionId(),input.teamId());
        lock(input.sessionId(),input.teamId(),input.revision(),session,true);
        var before = view(input.sessionId(),input.teamId(),session);
        db.sql("""
            update team_assessments set revision=revision+1,finalized_at=null,finalized_by=null,snapshot=null
            where session_id=? and team_id=?
            """).params(input.sessionId(),input.teamId()).update();
        access.audit(session.classId(),"ASSESSMENT_REOPENED",Long.toString(input.teamId()),
            json.writeValueAsString(Map.of("reason",input.reason(),"previous",before)));
        return view(input.sessionId(),input.teamId(),session);
    }
}
