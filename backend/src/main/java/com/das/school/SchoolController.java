package com.das.school;

import static com.das.ApiErrors.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import com.das.assessment.AssessmentService;
import tools.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class SchoolController {
    private static final String WRITE = "hasAnyRole('ADMIN','INSTRUCTOR')";
    private static final Set<String> RETAINED_AUDIT=Set.of("ASSESSMENT_FINALIZED","ASSESSMENT_REOPENED","AUDIT_LOG_DELETED");
    private final SchoolService school;
    private final JdbcClient db;
    private final Access access;
    private final StudentImports imports;
    private final AssessmentService assessments;
    private final ObjectMapper json;

    SchoolController(SchoolService school,JdbcClient db,Access access,StudentImports imports,
                     AssessmentService assessments,ObjectMapper json) {
        this.school = school;
        this.db = db;
        this.access = access;
        this.imports = imports;
        this.assessments=assessments;
        this.json=json;
    }

    record ClassInput(@Min(2000) @Max(2100) int academicYear, @NotBlank @Size(max=16) String semester,
                      @NotBlank @Size(max=100) String name) {}
    record PasteInput(@Positive long classId,StudentImports.Mode mode,@NotBlank @Size(max=200_000) String text) {}
    record ClassTransfer(@Positive long classId) {}

    @GetMapping("/classes")
    List<Map<String,Object>> classes() {
        return db.sql("""
            select c.*, e.id session_id, e.rubric_id, e.phase from classes c left join evaluation_sessions e on e.class_id=c.id
            where c.archived_at is null and (? or exists(select 1 from account_classes a where a.class_id=c.id and a.username=?))
            order by c.academic_year desc,c.semester,c.name
            """).params(access.admin(), access.username()).query().listOfRows();
    }

    @PostMapping("/classes")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Map<String, Long> addClass(@RequestBody @Valid ClassInput input) {
        long id = db.sql("insert into classes(academic_year,semester,name) values (?,?,?) returning id")
            .params(input.academicYear(), input.semester(), input.name().strip()).query(Long.class).single();
        setClassRubric(id,input);
        access.audit(id, "CLASS_CREATED", Long.toString(id));
        return Map.of("id", id);
    }

    @GetMapping("/admin/classes")
    @PreAuthorize("hasRole('ADMIN')")
    List<Map<String,Object>> manageClasses() {
        return db.sql("select id,academic_year,semester,name,archived_at from classes order by archived_at nulls first, academic_year desc,semester,name")
            .query().listOfRows();
    }

    @PutMapping("/classes/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    void updateClass(@PathVariable long id,@RequestBody @Valid ClassInput input) {
        var before=db.sql("select academic_year,semester from classes where id=? for update").param(id).query().listOfRows()
            .stream().findFirst().orElseThrow(()->missing("クラスが見つかりません。"));
        boolean periodChanged=!before.get("academic_year").equals(input.academicYear()) || !before.get("semester").equals(input.semester());
        if (periodChanged && db.sql("""
            select exists(select 1 from teams where class_id=:id)
                or exists(select 1 from evaluation_sessions where class_id=:id and phase='FINAL')
            """).param("id",id).query(Boolean.class).single()) {
            throw conflict("チーム登録後または最終審査開始後は、年度・学期を変更できません。クラス名は変更できます。");
        }
        db.sql("update classes set academic_year=?,semester=?,name=? where id=?")
            .params(input.academicYear(),input.semester(),input.name().strip(),id).update();
        if (periodChanged && setClassRubric(id,input)==0) {
            db.sql("delete from evaluation_sessions where class_id=?").param(id).update();
        }
        access.audit(id,"CLASS_UPDATED",Long.toString(id));
    }

    @DeleteMapping("/classes/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    void archiveClass(@PathVariable long id) {
        setClassArchived(id,true);
    }

    @PutMapping("/classes/{id}/restore")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    void restoreClass(@PathVariable long id) {
        setClassArchived(id,false);
    }

    private void setClassArchived(long id,boolean archive) {
        int changed=db.sql("""
            update classes set archived_at=case when :archive then now() else null end
            where id=:id and (archived_at is null)=:archive
            """).param("archive",archive).param("id",id).update();
        if (changed==0) {
            if (!db.sql("select exists(select 1 from classes where id=?)").param(id).query(Boolean.class).single()) {
                throw missing("クラスが見つかりません。");
            }
            return;
        }
        access.audit(id,archive?"CLASS_ARCHIVED":"CLASS_RESTORED",Long.toString(id));
    }

    private int setClassRubric(long id,ClassInput input) {
        return db.sql("""
            insert into evaluation_sessions(class_id,rubric_id,yeas_version)
            select ?, r.id,(select v.id from yeas_versions v where v.rubric_id=r.id order by published desc,id desc limit 1)
            from rubric_versions r where active and academic_year=? and semester=? order by r.id desc limit 1
            on conflict(class_id) do update set rubric_id=excluded.rubric_id,yeas_version=excluded.yeas_version
            """).params(id,input.academicYear(),input.semester()).update();
    }

    @GetMapping("/academic-years")
    List<Object> years() {
        return classes().stream().map(row -> row.get("academic_year")).distinct().toList();
    }

    @GetMapping("/semesters")
    List<Object> semesters(@RequestParam(required=false) Integer year) {
        return classes().stream().filter(row -> year == null || year.equals(row.get("academic_year")))
            .map(row -> row.get("semester")).distinct().toList();
    }

    @GetMapping("/evaluation-sessions")
    List<Map<String,Object>> sessions() {
        return classes().stream().filter(row -> row.get("session_id") != null).toList();
    }

    @PutMapping("/evaluation-sessions/{sessionId}/phase")
    @PreAuthorize(WRITE)
    @Transactional
    void openFinal(@PathVariable long sessionId) {
        long classId = db.sql("select class_id from evaluation_sessions where id=?")
            .param(sessionId).query(Long.class).optional().orElseThrow(() -> missing("評価セッションが見つかりません。"));
        school.lockClass(classId);
        if (db.sql("update evaluation_sessions set phase='FINAL' where id=? and phase='DEVELOPMENT'").param(sessionId).update()!=0) {
            access.audit(classId,"FINAL_PHASE_OPENED",Long.toString(sessionId));
        }
    }

    @GetMapping("/students")
    List<SchoolService.StudentView> students(@RequestParam long classId) {
        return school.students(classId);
    }

    @GetMapping("/students/{id}")
    SchoolService.StudentView student(@PathVariable long id) {
        return school.studentView(school.findStudent(id));
    }

    record Profile(SchoolService.StudentView student,Map<String,Object> team,AssessmentService.Individual result,
                   String phase,boolean finalized,List<Map<String,Object>> evidence,List<tools.jackson.databind.JsonNode> activity) {}

    @GetMapping("/students/{id}/profile")
    Profile studentProfile(@PathVariable long id) {
        var student=school.findStudent(id);
        var membership=db.sql("""
            select t.id,t.name,t.project_name,t.development_theme,e.id session_id,e.phase
            from team_members m join teams t on t.id=m.team_id
                left join evaluation_sessions e on e.class_id=t.class_id where m.student_id=?
            """).param(id).query().listOfRows().stream().findFirst().orElse(null);
        if(membership==null || membership.get("session_id")==null) return new Profile(school.studentView(student),membership,
            null,null,false,List.of(),List.of());
        long teamId=(long)membership.get("id");
        var view=assessments.view((long)membership.get("session_id"),teamId);
        var individual=view.result().individuals().stream().filter(row->row.studentId()==id).findFirst().orElse(null);
        var evidenceIds=view.marks().stream().filter(mark->mark.studentKey()==0 || mark.studentKey()==id)
            .map(AssessmentService.Mark::evidenceId).filter(Objects::nonNull).distinct().toList();
        var evidence=evidenceIds.isEmpty()?List.<Map<String,Object>>of():db.sql("""
            select id,title,source_url from assessment_evidence_catalog where team_id=:team and id in (:ids) order by id
            """).param("team",teamId).param("ids",evidenceIds).query().listOfRows();
        var activity=new ArrayList<tools.jackson.databind.JsonNode>();
        db.sql("""
            select distinct on(r.id) j.result::text snapshot from jobs j join repositories r on r.id=j.repository_id
            where r.team_id=? and j.status='SUCCEEDED' and j.kind='GITHUB' order by r.id,j.id desc
            """).param(teamId).query(String.class).list().forEach(result->json.readTree(result).path("studentChanges").valueStream()
                .filter(row->row.path("studentId").asLong()==id).forEach(activity::add));
        return new Profile(school.studentView(student),membership,individual,view.phase(),view.finalized(),evidence,activity);
    }

    @PostMapping("/students")
    @PreAuthorize(WRITE)
    SchoolService.StudentView addStudent(@RequestBody @Valid SchoolService.StudentInput input) {
        return school.saveStudent(null, input);
    }

    @PutMapping("/students/{id}")
    @PreAuthorize(WRITE)
    SchoolService.StudentView updateStudent(@PathVariable long id, @RequestBody @Valid SchoolService.StudentInput input) {
        return school.saveStudent(id, input);
    }

    @DeleteMapping("/students/{id}")
    @PreAuthorize(WRITE)
    void archiveStudent(@PathVariable long id) {
        school.archiveStudent(id);
    }

    @PutMapping("/students/{id}/restore")
    @PreAuthorize(WRITE)
    void restoreStudent(@PathVariable long id) {
        school.restoreStudent(id);
    }

    @PutMapping("/students/{id}/class")
    @PreAuthorize(WRITE)
    SchoolService.StudentView transferStudent(@PathVariable long id,@RequestBody @Valid ClassTransfer input) {
        return school.transferStudent(id,input.classId());
    }

    @PostMapping("/students/import")
    @PreAuthorize(WRITE)
    StudentImports.Result importStudents(@RequestBody @Valid StudentImports.Commit input) {
        return imports.commit(input);
    }

    @PostMapping("/students/import/preview")
    @PreAuthorize(WRITE)
    StudentImports.Preview preview(@RequestBody @Valid PasteInput input) {
        access.requireClass(input.classId());
        return imports.preview(input.classId(),Objects.requireNonNullElse(input.mode(),StudentImports.Mode.UPSERT),StudentImportFiles.pasted(input.text()));
    }

    @PostMapping(path="/students/import/excel-preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(WRITE)
    StudentImports.Preview previewStudentExcel(@RequestParam long classId,@RequestParam MultipartFile file,
        @RequestParam(defaultValue="UPSERT") StudentImports.Mode mode) {
        access.requireClass(classId);
        return imports.preview(classId,mode,StudentImportFiles.excel(file));
    }

    @PostMapping(path="/students/import/csv-preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(WRITE)
    StudentImports.Preview previewStudentCsv(@RequestParam long classId,@RequestParam MultipartFile file,
        @RequestParam(defaultValue="UPSERT") StudentImports.Mode mode) {
        access.requireClass(classId);
        return imports.preview(classId,mode,StudentImportFiles.csv(file));
    }

    @GetMapping({"/teams", "/classes/{classId}/teams"})
    List<Map<String,Object>> teams(@PathVariable(required=false) Long classId, @RequestParam(name="classId",required=false) Long classFilter) {
        Long selected = classId == null ? classFilter : classId;
        if (selected == null) throw invalid("クラスを選択してください。");
        access.requireClass(selected);
        return db.sql("""
            select t.*, a.finalized_at from teams t left join team_assessments a on a.team_id=t.id
            where t.class_id=? order by t.name
            """).param(selected).query().listOfRows();
    }

    @GetMapping("/teams/{id}")
    Map<String,Object> team(@PathVariable long id) {
        access.requireTeam(id);
        return db.sql("select * from teams where id=?").param(id).query().singleRow();
    }

    @PostMapping("/teams")
    @PreAuthorize(WRITE)
    Map<String,Long> addTeam(@RequestBody @Valid SchoolService.TeamInput input) {
        return Map.of("id", school.saveTeam(null, input));
    }

    @PutMapping("/teams/{id}")
    @PreAuthorize(WRITE)
    Map<String,Long> updateTeam(@PathVariable long id, @RequestBody @Valid SchoolService.TeamInput input) {
        return Map.of("id", school.saveTeam(id, input));
    }

    @DeleteMapping("/teams/{id}")
    @PreAuthorize(WRITE)
    void deleteTeam(@PathVariable long id) {
        school.deleteTeam(id);
    }

    @GetMapping("/teams/{id}/members")
    List<Map<String,Object>> members(@PathVariable long id) {
        return school.members(id);
    }

    @GetMapping("/teams/{id}/members/{studentId}/roles")
    List<Map<String,Object>> memberRoles(@PathVariable long id, @PathVariable long studentId) {
        access.requireTeam(id);
        return db.sql("select r.* from role_master r join role_assignments a on a.role_code=r.code where a.team_id=? and a.student_id=? order by r.code")
            .params(id, studentId).query().listOfRows();
    }

    @GetMapping("/roles")
    List<Map<String,Object>> roles() {
        return db.sql("select * from role_master order by case code when 'PL' then 1 when 'TL' then 2 when 'DL' then 3 when 'DBL' then 4 else 5 end")
            .query().listOfRows();
    }

    @GetMapping("/roles/{role}/members")
    List<Map<String,Object>> roleMembers(@PathVariable String role, @RequestParam long classId) {
        access.requireClass(classId);
        return db.sql("""
            select s.id,s.name,s.student_number,t.id team_id,t.name team_name from role_assignments a
            join students s on s.id=a.student_id join teams t on t.id=a.team_id
            where a.role_code=? and s.class_id=? order by t.name,s.student_number
            """).params(role, classId).query().listOfRows();
    }

    @GetMapping("/audit-logs")
    @PreAuthorize(WRITE)
    List<Map<String,Object>> audit(@RequestParam(required=false) Long classId,
                                   @RequestParam(required=false) @Positive Long before) {
        if (!access.admin()) {
            if (classId==null) throw new org.springframework.security.access.AccessDeniedException("管理者の権限が必要です。");
            access.requireClass(classId);
        }
        return db.sql("""
            select id,username,action,subject,detail::text detail,created_at,
                action not in (:retained) deletable
            from audit_logs where class_id is not distinct from cast(:id as bigint)
                and (cast(:before as bigint) is null or id<:before)
            order by id desc limit 250
            """).param("retained",RETAINED_AUDIT).param("id",classId).param("before",before).query().listOfRows();
    }

    @DeleteMapping("/audit-logs/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    void deleteAudit(@PathVariable long id) {
        var row=db.sql("select class_id,action from audit_logs where id=? for update").param(id).query().listOfRows().stream()
            .findFirst().orElseThrow(()->missing("監査ログが見つかりません。"));
        String action=(String)row.get("action");
        if (RETAINED_AUDIT.contains(action)) {
            throw conflict("評価の確定・再開と監査ログの削除記録は保持します。");
        }
        db.sql("delete from audit_logs where id=?").param(id).update();
        access.audit((Long)row.get("class_id"),"AUDIT_LOG_DELETED",Long.toString(id)+": "+action);
    }
}
