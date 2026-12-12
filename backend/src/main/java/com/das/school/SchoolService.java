package com.das.school;

import static com.das.ApiErrors.*;
import java.util.*;
import java.time.LocalDate;
import java.util.stream.Collectors;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SchoolService {
    record StudentInput(@Positive long classId, @NotBlank @Size(max=40) String studentNumber,
                        @NotBlank @Size(max=120) String name,
                        @Size(max=39) @Pattern(regexp="[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*") String githubLogin,
                        @Min(1) @Max(8) Short yearLevel,@Positive Long githubUserId,
                        @Email @Size(max=254) String commitEmail,@Size(max=500) String responsibility,
                        @Size(max=2000) String notes) {
        StudentInput(long classId,String number,String name,String github) {
            this(classId,number,name,github,null,null,null,null,null);
        }
    }
    record StudentView(long id,long classId,String studentNumber,String name,String githubLogin,boolean active,
                       Short yearLevel,Long githubUserId,String commitEmail,String responsibility,String notes) {}

    record MemberInput(@Positive long studentId, @NotEmpty @Size(max=5) List<@NotBlank String> roles) {}
    record TeamInput(@Positive long classId, @NotBlank @Size(max=120) String name,
        @NotBlank @Size(max=160) String projectName, int format,
        @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/-]{0,99}") String baselineRef,
        @NotNull @Size(max=5) List<@Valid MemberInput> members,
        @Size(max=200) String developmentTheme,@Size(max=2000) String developmentPurpose,
        LocalDate startDate,LocalDate endDate,@Pattern(regexp="BEGINNER|INTERMEDIATE|ADVANCED") String difficulty,
        @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/-]{0,99}") String finalRef) {}

    private final JdbcClient db;
    private final Access access;
    private final StudentRepository students;
    SchoolService(JdbcClient db, Access access, StudentRepository students) {
        this.db = db;
        this.access = access;
        this.students = students;
    }

    Student findStudent(long id) {
        Student student = students.findById(id).orElseThrow(() -> missing("学生が見つかりません。"));
        access.requireClass(student.classId);
        return student;
    }

    List<StudentView> students(long classId) {
        access.requireClass(classId);
        return students.findAllByClassIdOrderByStudentNumber(classId).stream().map(this::studentView).toList();
    }

    StudentView studentView(Student student) {
        return new StudentView(student.id,student.classId,student.studentNumber,student.name,student.githubLogin,
            student.active,student.yearLevel,student.githubUserId,access.canWrite()?student.commitEmail:null,
            student.responsibility,access.canWrite()?student.notes:null);
    }

    @Transactional
    StudentView saveStudent(Long id, StudentInput input) {
        lockClass(input.classId());
        Student student = id == null ? new Student() : findStudent(id);
        if (id != null && student.classId != input.classId()) throw invalid("所属クラスを変更できません。");
        return persistStudent(student,input);
    }

    StudentView persistStudent(Student student,StudentInput input) {
        boolean newStudent=student.id==null;
        student.classId = input.classId();
        student.studentNumber = input.studentNumber().strip();
        student.name = input.name().strip();
        student.githubLogin = input.githubLogin();
        student.yearLevel=input.yearLevel();
        student.githubUserId=input.githubUserId();
        student.commitEmail=clean(input.commitEmail());
        student.responsibility=clean(input.responsibility());
        student.notes=clean(input.notes());
        students.saveAndFlush(student);
        access.audit(student.classId,newStudent?"STUDENT_CREATED":"STUDENT_UPDATED",student.id.toString());
        return studentView(student);
    }

    void lockClass(long classId) {
        access.requireClass(classId);
        db.sql("select id from classes where id=? and archived_at is null for no key update").param(classId).query(Long.class).optional()
            .orElseThrow(()->missing("クラスが見つかりません。"));
    }

    @Transactional
    StudentView transferStudent(long id,long targetClassId) {
        long sourceClassId=studentClass(id);
        if (sourceClassId==targetClassId) throw invalid("移動先に別のクラスを選んでください。");
        access.requireClass(sourceClassId);
        access.requireClass(targetClassId);
        lockClass(Math.min(sourceClassId,targetClassId));
        lockClass(Math.max(sourceClassId,targetClassId));
        long currentClass=db.sql("select class_id from students where id=? for update").param(id).query(Long.class).single();
        if (currentClass!=sourceClassId) throw conflict("所属クラスが変更されています。学生一覧を読み込んでください。");
        if (db.sql("""
            select exists(select 1 from team_members where student_id=?)
                or exists(select 1 from assessment_items where student_key=?)
                or exists(select 1 from evaluation_notes where student_key=?)
            """).params(id,id,id).query(Boolean.class).single()) {
            throw conflict("所属チーム・役職・評価のある学生はクラスを移動できません。");
        }
        Student student=findStudent(id);
        student.classId=targetClassId;
        students.saveAndFlush(student);
        access.audit(sourceClassId,"STUDENT_TRANSFERRED",Long.toString(id));
        access.audit(targetClassId,"STUDENT_TRANSFERRED",Long.toString(id));
        return studentView(student);
    }

    private long studentClass(long id) {
        return db.sql("select class_id from students where id=?").param(id).query(Long.class).optional()
            .orElseThrow(()->missing("学生が見つかりません。"));
    }

    private String clean(String value) { return value==null||value.isBlank()?null:value.strip(); }

    @Transactional
    void archiveStudent(long id) {
        setStudentActive(id,false);
    }

    @Transactional
    void restoreStudent(long id) {
        setStudentActive(id,true);
    }

    private void setStudentActive(long id,boolean active) {
        long classId=studentClass(id);
        lockClass(classId);
        Student student = findStudent(id);
        if (student.classId!=classId) throw conflict("所属クラスが変更されています。学生一覧を読み込んでください。");
        if (student.active==active) return;
        if (!active && db.sql("select exists(select 1 from team_members where student_id=?)").param(id).query(Boolean.class).single()) {
            throw conflict("所属チームがある学生は、チーム編成を変更してから無効化してください。");
        }
        student.active = active;
        access.audit(classId,active?"STUDENT_RESTORED":"STUDENT_ARCHIVED",Long.toString(id));
    }

    List<Map<String,Object>> members(long teamId) {
        access.requireTeam(teamId);
        return db.sql("""
            select s.id, s.name, s.student_number, s.github_login,
              coalesce((select string_agg(r.role_code, ',' order by r.role_code)
                from role_assignments r where r.team_id=m.team_id and r.student_id=m.student_id), '') roles
            from team_members m join students s on s.id=m.student_id where m.team_id=? order by s.student_number
            """).param(teamId).query().listOfRows();
    }

    @Transactional
    long saveTeam(Long id, TeamInput input) {
        lockClass(input.classId());
        validateTeam(input);
        if (id == null) {
            id = db.sql("insert into teams(class_id,name,project_name,format,baseline_ref,development_theme,development_purpose,start_date,end_date,difficulty,final_ref) values (?,?,?,?,?,?,?,?,?,?,?) returning id")
                .params(input.classId(),input.name().strip(),input.projectName().strip(),input.format(),input.baselineRef(),
                    clean(input.developmentTheme()),clean(input.developmentPurpose()),input.startDate(),input.endDate(),input.difficulty(),input.finalRef())
                .query(Long.class).single();
        } else {
            if (access.requireTeam(id) != input.classId()) throw invalid("所属クラスを変更できません。");
            db.sql("select id from teams where id=? for update").param(id).query(Long.class).single();
            if (db.sql("select exists(select 1 from team_assessments where team_id=?)").param(id).query(Boolean.class).single()) {
                throw conflict("評価入力開始後はチーム編成を変更できません。");
            }
            db.sql("update teams set name=?,project_name=?,format=?,baseline_ref=?,development_theme=?,development_purpose=?,start_date=?,end_date=?,difficulty=?,final_ref=? where id=?")
                .params(input.name().strip(),input.projectName().strip(),input.format(),input.baselineRef(),
                    clean(input.developmentTheme()),clean(input.developmentPurpose()),input.startDate(),input.endDate(),input.difficulty(),input.finalRef(),id).update();
            clearTeamMembers(id);
        }
        for (MemberInput member : input.members()) {
            db.sql("insert into team_members values (?,?,?)").params(id, input.classId(), member.studentId()).update();
            for (String role : member.roles()) {
                db.sql("insert into role_assignments values (?,?,?)").params(id, member.studentId(), role).update();
            }
        }
        access.audit(input.classId(), "TEAM_SAVED", id.toString());
        return id;
    }

    @Transactional
    void deleteTeam(long id) {
        long classId=access.requireTeam(id);
        lockClass(classId);
        db.sql("select id from teams where id=? for update").param(id).query(Long.class).optional()
            .orElseThrow(()->missing("チームが見つかりません。"));
        if (db.sql("""
            select exists(select 1 from team_assessments where team_id=:id)
                or exists(select 1 from evaluation_notes where team_id=:id)
                or exists(select 1 from evidence where team_id=:id)
                or exists(select 1 from deliverables where team_id=:id)
                or exists(select 1 from deliverable_checks where team_id=:id)
                or exists(select 1 from repositories where team_id=:id)
                or exists(select 1 from ai_jobs where team_id=:id)
                or exists(select 1 from ai_results where team_id=:id)
            """).param("id",id).query(Boolean.class).single()) {
            throw conflict("評価・提出物・チェック記録・GitHub登録などがあるチームは削除できません。関連する登録を確認してください。");
        }
        clearTeamMembers(id);
        db.sql("delete from teams where id=?").param(id).update();
        access.audit(classId,"TEAM_DELETED",Long.toString(id));
    }

    private void clearTeamMembers(long id) {
        db.sql("delete from role_assignments where team_id=?").param(id).update();
        db.sql("delete from team_members where team_id=?").param(id).update();
    }

    private void validateTeam(TeamInput input) {
        if (input.startDate()!=null && input.endDate()!=null && input.endDate().isBefore(input.startDate())) {
            throw invalid("開発終了日は開始日以降にしてください。");
        }
        if (input.format()<1 || input.format()>5 || input.members().size() != input.format()
            || input.members().stream().map(MemberInput::studentId).distinct().count() != input.format()) {
            throw invalid("チームは1〜5名で編成し、選択した人数と役職の担当者数を一致させてください。");
        }
        var roles = input.members().stream().flatMap(member -> member.roles().stream()).toList();
        var roleMaster = new HashSet<>(db.sql("select code from role_master").query(String.class).list());
        if (roles.size() != roleMaster.size() || !roleMaster.equals(Set.copyOf(roles))) {
            throw invalid("5役職を重複なく割り当ててください。");
        }
        var studentIds = input.members().stream().map(MemberInput::studentId).collect(Collectors.toSet());
        if (db.sql("select count(*) from students where class_id=:class and active and id in (:ids)")
                .param("class", input.classId()).param("ids", studentIds).query(Integer.class).single() != input.format()) {
            throw invalid("同一クラスの有効な学生を選択してください。");
        }
    }
}
