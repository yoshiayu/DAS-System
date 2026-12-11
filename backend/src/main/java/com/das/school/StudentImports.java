package com.das.school;

import static com.das.ApiErrors.*;
import static com.das.school.StudentImportFiles.clean;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import com.das.school.SchoolService.StudentInput;
import com.das.school.SchoolService.StudentView;
import com.das.school.StudentImportFiles.Row;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
class StudentImports {
    enum Mode { INSERT_ONLY, UPDATE_ONLY, UPSERT }
    enum Action { INSERT, UPDATE, UNCHANGED, ERROR }
    record Issue(String column,String reason,String fix,boolean duplicate) {}
    record Change(String column,String before,String after) {}
    record Plan(Row source,String studentNumber,Action action,StudentView before,StudentInput after,List<Issue> issues,List<Change> changes) {}
    record Counts(int total,int inserted,int updated,int unchanged,int skipped,int errors,int duplicates) {}
    record Preview(long classId,Mode mode,List<Plan> rows,Counts counts,String revision) {}
    record Commit(@Positive long classId, @NotNull Mode mode, @NotEmpty @Size(max=StudentImportFiles.MAX_ROWS)
                  List<@NotNull @Valid Row> rows, @NotBlank @Size(max=64) String revision) {}
    record Result(boolean applied,Counts counts,Preview preview) {}

    private final SchoolService school;
    private final StudentRepository students;
    private final Access access;
    private final JdbcClient db;
    private final Validator validator;
    private final ObjectMapper json;

    StudentImports(SchoolService school,StudentRepository students,Access access,JdbcClient db,Validator validator,ObjectMapper json) {
        this.school=school;
        this.students=students;
        this.access=access;
        this.db=db;
        this.validator=validator;
        this.json=json;
    }

    @Transactional(readOnly=true)
    Preview preview(long classId,Mode mode,List<Row> rows) {
        return plan(classId,mode,rows);
    }

    @Transactional
    Result commit(Commit input) {
        school.lockClass(input.classId());
        db.sql("select id from students where class_id=? order by id for no key update")
            .param(input.classId()).query(Long.class).list();
        Preview current=plan(input.classId(),input.mode(),input.rows());
        if (current.counts().errors()>0 || !current.revision().equals(input.revision())) {
            Counts counts=current.counts();
            return new Result(false,new Counts(counts.total(),0,0,counts.unchanged(),
                counts.total()-counts.unchanged()-counts.errors(),counts.errors(),counts.duplicates()),current);
        }
        for (Plan row:current.rows()) {
            if (row.action()==Action.UNCHANGED) continue;
            try {
                school.persistStudent(row.before()==null?new Student():school.findStudent(row.before().id()),row.after());
            } catch(DataIntegrityViolationException failure) {
                LoggerFactory.getLogger(StudentImports.class).warn("Roster import rejected for class {} at source line {}",
                    input.classId(),row.source().line());
                var error=conflict(row.source().location()+"、学籍番号 "+row.studentNumber()+
                    " の登録・更新が競合しました。名簿を再読み込みしてプレビューからやり直してください。全件を取り消しました。");
                Counts counts=current.counts();
                error.getBody().setProperty("counts",new Counts(counts.total(),0,0,counts.unchanged(),
                    counts.total()-counts.unchanged()-1,1,0));
                throw error;
            }
        }
        return new Result(true,current.counts(),null);
    }

    private Preview plan(long classId,Mode mode,List<Row> rows) {
        access.requireClass(classId);
        if (!db.sql("select exists(select 1 from classes where id=?)").param(classId).query(Boolean.class).single())
            throw missing("クラスが見つかりません。");
        var existing=new HashMap<String,Student>();
        var numericNumbers=new HashMap<String,List<String>>();
        var holders=new HashMap<String,Student>();
        for (Student student:students.findAllByClassIdOrderByStudentNumber(classId)) {
            existing.put(student.studentNumber,student);
            if (student.studentNumber.matches("[0-9]+")) {
                numericNumbers.computeIfAbsent(withoutLeadingZeros(student.studentNumber),key->new ArrayList<>()).add(student.studentNumber);
            }
            identifiers(values(student)).forEach((column,key)->holders.put(column+":"+key,student));
        }
        var numberCounts=new HashMap<String,Integer>();
        for (Row row:rows) if (row.value("studentNumber")!=null) numberCounts.merge(row.value("studentNumber"),1,Integer::sum);

        var plans=new ArrayList<Plan>();
        var inputOwners=new HashMap<String,Set<String>>();
        for (Row source:rows) {
            String number=source.value("studentNumber");
            Student student=existing.get(number);
            StudentView before=student==null?null:school.studentView(student);
            var issues=new ArrayList<Issue>();
            if (source.wrongColumnCount()) issues.add(new Issue("列数","指定された列数と一致しません。",
                "貼り付け".equals(source.sheet())?"タブで区切り、学籍番号・氏名・GitHubユーザー名の順で入力してください。":
                    "空欄の列もカンマで区切り、見出しと同じ列数にしてください。",false));
            if (number==null) issues.add(new Issue("学籍番号","学籍番号が未入力です。","元の名簿どおりの学籍番号を入力してください。",false));
            if (source.uncertainNumber()) issues.add(new Issue("学籍番号","Excelの数値セルから元の学籍番号を特定できません。","先頭の0を含む元の番号を文字列として入力してください。",false));
            if (number!=null && numberCounts.get(number)>1) issues.add(new Issue("学籍番号","ファイル内で同じ学籍番号が複数行にあります。","1人につき1行にまとめてください。",true));
            if (student!=null && mode==Mode.INSERT_ONLY) issues.add(new Issue("学籍番号","このクラスに登録済みです。","更新モードを選ぶか、この行を除外してください。",true));
            if (number!=null && student==null && number.matches("[0-9]+") && numericNumbers.containsKey(withoutLeadingZeros(number))) {
                issues.add(new Issue("学籍番号","先頭の0だけが異なる登録済み番号があります（"+
                    String.join("、",numericNumbers.get(withoutLeadingZeros(number)))+"）。","元の番号を確認し、正確な文字列を入力してください。",false));
            } else if (number!=null && student==null && mode==Mode.UPDATE_ONLY) {
                issues.add(new Issue("学籍番号","このクラスに登録されていません。","学籍番号とクラスを確認するか、UPSERTを選んでください。",false));
            }
            StudentInput supplied=parse(classId,source,issues);
            if (student==null && supplied.name()==null) issues.add(new Issue("氏名","新規登録に必要な氏名が未入力です。","学生の氏名を入力してください。",false));
            identifiers(supplied).forEach((column,key)->{
                Student owner=holders.get(column+":"+key);
                if (owner!=null && !owner.studentNumber.equals(number)) issues.add(new Issue(label(column),
                    "学籍番号 "+owner.studentNumber+"（"+owner.name+"）に登録済みです。","本人の値を確認し、他の学生と重複しない値に修正してください。",true));
                if (number!=null) inputOwners.computeIfAbsent(column+":"+key,ignored->new TreeSet<>()).add(number);
            });
            StudentInput after=student==null?supplied:merge(values(student),supplied);
            Action action=student==null?Action.INSERT:after.equals(values(student))?Action.UNCHANGED:Action.UPDATE;
            plans.add(new Plan(source,number,action,before,after,issues,changes(student==null?null:values(student),after)));
        }

        var checked=new ArrayList<Plan>();
        for (Plan plan:plans) {
            var issues=new ArrayList<>(plan.issues());
            identifiers(plan.after()).forEach((column,key)->{
                var owners=inputOwners.getOrDefault(column+":"+key,Set.of());
                if (owners.size()>1 && plan.studentNumber()!=null && owners.contains(plan.studentNumber())) {
                    issues.add(new Issue(label(column),"ファイル内の学籍番号 "+String.join("、",owners)+" で重複しています。",
                        "同じ値を複数の学生に入力しないでください。",true));
                }
            });
            checked.add(new Plan(plan.source(),plan.studentNumber(),issues.isEmpty()?plan.action():Action.ERROR,
                plan.before(),plan.after(),List.copyOf(issues),plan.changes()));
        }
        int inserts=count(checked,Action.INSERT),updates=count(checked,Action.UPDATE),unchanged=count(checked,Action.UNCHANGED);
        var counts=new Counts(rows.size(),inserts,updates,unchanged,0,count(checked,Action.ERROR),
            (int)checked.stream().filter(plan->plan.issues().stream().anyMatch(Issue::duplicate)).count());
        // The same ordered before/after state must be present when applying under the class lock.
        var state=checked.stream().map(row->Arrays.asList(row.source().line(),row.source().sheet(),row.action(),row.before(),row.after())).toList();
        return new Preview(classId,mode,List.copyOf(checked),counts,hash(List.of(classId,mode,state)));
    }

    private StudentInput parse(long classId,Row row,List<Issue> issues) {
        var year=number(row,"yearLevel",Short::valueOf,issues);
        var githubId=number(row,"githubUserId",Long::valueOf,issues);
        var supplied=new StudentInput(classId,row.value("studentNumber"),row.value("name"),row.value("githubLogin"),year,githubId,
            row.value("commitEmail"),row.value("responsibility"),row.value("notes"));
        for (String field:List.of("studentNumber","name","githubLogin","yearLevel","githubUserId","commitEmail","responsibility","notes")) {
            if (row.value(field)==null || (field.equals("yearLevel") && year==null) || (field.equals("githubUserId") && githubId==null)) continue;
            if (!validator.validateProperty(supplied,field).isEmpty()) issues.add(switch(field) {
                case "githubLogin" -> new Issue(label(field),"GitHubユーザー名の形式が不正です。",
                    "1〜39文字の半角英数字と単独のハイフンを使用し、先頭・末尾のハイフン、@、URLは除いてください。",false);
                case "yearLevel" -> new Issue(label(field),"学年が範囲外です。","1〜8の半角整数を入力してください。",false);
                case "githubUserId" -> new Issue(label(field),"GitHubユーザーIDが範囲外です。","正の半角整数を入力してください。",false);
                case "commitEmail" -> new Issue(label(field),"メールアドレスの形式または長さが不正です。","254文字以内の有効なメールアドレスを入力してください。",false);
                default -> new Issue(label(field),"入力が長すぎます。",
                    switch(field) {case "studentNumber"->"40文字以内";case "name"->"120文字以内";case "responsibility"->"500文字以内";default->"2,000文字以内";}+
                        "で入力してください。",false);
            });
        }
        return supplied;
    }

    private static <T> T number(Row row,String field,java.util.function.Function<String,T> converter,List<Issue> issues) {
        String value=row.value(field);
        if (value==null) return null;
        try { return converter.apply(value); }
        catch(NumberFormatException failure) {
            issues.add(new Issue(label(field),"整数として読み込めません。","半角の整数を入力してください。",false));
            return null;
        }
    }

    static StudentInput values(Student student) {
        return new StudentInput(student.classId,student.studentNumber,student.name,student.githubLogin,student.yearLevel,
            student.githubUserId,student.commitEmail,student.responsibility,student.notes);
    }

    private static StudentInput merge(StudentInput before,StudentInput supplied) {
        return new StudentInput(before.classId(),before.studentNumber(),keep(before.name(),supplied.name()),
            keep(before.githubLogin(),supplied.githubLogin()),keep(before.yearLevel(),supplied.yearLevel()),
            keep(before.githubUserId(),supplied.githubUserId()),keep(before.commitEmail(),supplied.commitEmail()),
            keep(before.responsibility(),supplied.responsibility()),keep(before.notes(),supplied.notes()));
    }

    private static List<Change> changes(StudentInput before,StudentInput after) {
        var changes=new ArrayList<Change>();
        for (String field:List.of("name","githubLogin","yearLevel","githubUserId","commitEmail","responsibility","notes")) {
            String previous=value(before,field),next=value(after,field);
            if (!Objects.equals(previous,next)) changes.add(new Change(label(field),previous,next));
        }
        return List.copyOf(changes);
    }

    private static String value(StudentInput input,String field) {
        if (input==null) return null;
        return Objects.toString(switch(field) {
            case "name" -> input.name();
            case "githubLogin" -> input.githubLogin();
            case "yearLevel" -> input.yearLevel();
            case "githubUserId" -> input.githubUserId();
            case "commitEmail" -> input.commitEmail();
            case "responsibility" -> input.responsibility();
            case "notes" -> input.notes();
            default -> throw new IllegalArgumentException("Unknown student profile field");
        },null);
    }

    private static <T> T keep(T before,T supplied) { return supplied==null?before:supplied; }

    private static Map<String,String> identifiers(StudentInput input) {
        var result=new LinkedHashMap<String,String>();
        if (input.githubLogin()!=null) result.put("githubLogin",input.githubLogin().toLowerCase(Locale.ROOT));
        if (input.githubUserId()!=null) result.put("githubUserId",input.githubUserId().toString());
        if (input.commitEmail()!=null) result.put("commitEmail",input.commitEmail().toLowerCase(Locale.ROOT));
        return result;
    }

    private static String label(String field) { return StudentImportFiles.COLUMNS.get(field).getFirst(); }
    private static String withoutLeadingZeros(String digits) { return digits.replaceFirst("^0+(?!$)",""); }
    private static int count(List<Plan> plans,Action action) { return (int)plans.stream().filter(row->row.action()==action).count(); }

    private String hash(Object state) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                json.writeValueAsString(state).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
