package com.das.assessment;

import static com.das.ApiErrors.*;
import java.util.*;
import java.math.BigDecimal;
import java.io.IOException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1")
class AssessmentController {
    private static final String WRITE = "hasAnyRole('ADMIN','INSTRUCTOR')";
    private final AssessmentService assessments;
    private final JdbcClient db;
    private final Access access;
    private final YeasCatalog yeas;

    AssessmentController(AssessmentService assessments, JdbcClient db, Access access,YeasCatalog yeas) {
        this.assessments = assessments;
        this.db = db;
        this.access = access;
        this.yeas = yeas;
    }

    @GetMapping("/yeas/catalog")
    YeasCatalog.Catalog catalog(@RequestParam long classId,@RequestParam(required=false) String version) {
        return yeas.forClass(classId,version);
    }

    @GetMapping("/rubrics")
    List<Map<String,Object>> rubrics() {
        return db.sql("select * from rubric_versions order by academic_year desc,id").query().listOfRows();
    }

    @GetMapping("/rubrics/{rubricId}/items")
    List<AssessmentService.Item> rubric(@PathVariable String rubricId) {
        return assessments.rubric(rubricId);
    }

    @GetMapping("/assessments/teams/{teamId}")
    AssessmentService.View team(@RequestParam long sessionId, @PathVariable long teamId) {
        return assessments.view(sessionId, teamId);
    }

    @GetMapping("/assessments/students/{studentId}")
    AssessmentService.Individual student(@RequestParam long sessionId, @PathVariable long studentId) {
        long teamId = db.sql("select team_id from team_members where student_id=?").param(studentId).query(Long.class)
            .optional().orElseThrow(() -> missing("学生の所属がありません。"));
        return assessments.view(sessionId,teamId).result().individuals().stream().filter(row -> row.studentId()==studentId)
            .findFirst().orElseThrow(() -> missing("学生の評価がありません。"));
    }

    record Preview(@Positive long sessionId,@Positive long teamId,@PositiveOrZero long studentKey,
                   @NotBlank String itemCode,@NotNull Scoring.Grade grade) {}

    @PostMapping("/assessments/item-preview")
    @PreAuthorize(WRITE)
    Map<String,java.math.BigDecimal> preview(@Valid @RequestBody Preview input) {
        return Map.of("points",assessments.preview(input.sessionId(),input.teamId(),input.studentKey(),input.itemCode(),input.grade()));
    }

    @GetMapping("/assessments/import/template")
    @PreAuthorize(WRITE)
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    ResponseEntity<byte[]> excelTemplate(@RequestParam long sessionId,@RequestParam long teamId) throws IOException {
        var view=editableView(sessionId,teamId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .headers(headers->headers.setContentDisposition(ContentDisposition.attachment()
                .filename("das-assessment-template-team-"+teamId+".xlsx").build()))
            .body(AssessmentTemplate.write(view,evidence(teamId),yeas.version(view.yeasVersion())));
    }

    @PostMapping(path="/assessments/import/preview", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(WRITE)
    AssessmentExcel.Preview importExcel(@RequestParam long sessionId,@RequestParam long teamId,@RequestParam MultipartFile file) {
        return AssessmentExcel.preview(file,editableView(sessionId,teamId),evidence(teamId));
    }

    private AssessmentService.View editableView(long sessionId,long teamId) {
        var view=assessments.view(sessionId,teamId);
        if (!view.phase().equals("FINAL") || view.finalized()) throw conflict("評価用Excelは最終審査の未確定評価で使用できます。");
        return view;
    }

    private List<AssessmentExcel.EvidenceOption> evidence(long teamId) {
        return db.sql("select id,title from assessment_evidence_catalog where team_id=? order by id").param(teamId)
            .query((rs,n)->new AssessmentExcel.EvidenceOption(rs.getLong(1),rs.getString(2))).list();
    }

    @PutMapping("/assessments/draft")
    @PreAuthorize(WRITE)
    AssessmentService.View save(@Valid @RequestBody AssessmentService.Draft draft) {
        return assessments.save(draft);
    }

    @PostMapping("/assessments/calculate")
    AssessmentService.Result calculate(@Valid @RequestBody AssessmentService.Transition input) {
        return assessments.view(input.sessionId(),input.teamId()).result();
    }

    record NarrativeInput(@Positive long sessionId,@Positive long teamId,@PositiveOrZero long studentKey,
                          @NotNull @Valid AssessmentService.Narrative narrative) {}

    @GetMapping("/assessments/narrative")
    AssessmentService.Narrative narrative(@RequestParam long sessionId,@RequestParam long teamId,@RequestParam long studentKey) {
        return assessments.narrative(sessionId,teamId,studentKey);
    }

    @PutMapping("/assessments/narrative")
    @PreAuthorize(WRITE)
    void saveNarrative(@Valid @RequestBody NarrativeInput input) {
        assessments.saveNarrative(input.sessionId(),input.teamId(),input.studentKey(),input.narrative());
    }

    @PostMapping("/assessments/finalize")
    @PreAuthorize(WRITE)
    AssessmentService.View finalize(@Valid @RequestBody AssessmentService.Transition input) {
        return assessments.finalizeAssessment(input);
    }

    @PostMapping("/assessments/reopen")
    @PreAuthorize(WRITE)
    AssessmentService.View reopen(@Valid @RequestBody AssessmentService.Transition input) {
        return assessments.reopen(input);
    }

    @GetMapping({"/assessments", "/charts/comparison"})
    List<AssessmentService.View> comparison(@RequestParam long classId, @RequestParam long sessionId) {
        access.requireClass(classId);
        return db.sql("select id from teams where class_id=? order by name").param(classId).query(Long.class).list()
            .stream().map(id -> assessments.view(sessionId,id)).toList();
    }

    record RoleProfile(long teamId,String team,long studentId,String student,String role,BigDecimal points,
                       int maximum,List<AssessmentService.Mark> items) {}

    @GetMapping("/charts/roles")
    List<RoleProfile> roleProfiles(@RequestParam long classId,@RequestParam long sessionId) {
        var results=new ArrayList<RoleProfile>();
        for (var team:comparison(classId,sessionId)) {
            if (!team.finalized()) continue;
            for (var student:team.members()) {
                for (String role:student.roles()) {
                    Set<String> codes=team.items().stream().filter(item->item.category().equals(role))
                        .map(AssessmentService.Item::code).collect(java.util.stream.Collectors.toSet());
                    var marks=team.marks().stream().filter(mark->mark.studentKey()==student.id() && codes.contains(mark.itemCode())).toList();
                    int maximum=team.items().stream().filter(item->codes.contains(item.code())).mapToInt(AssessmentService.Item::points).sum();
                    if (maximum>0 && marks.size()==codes.size()) results.add(new RoleProfile(team.teamId(),team.teamName(),
                        student.id(),student.name(),role,Scoring.sum(marks.stream().map(AssessmentService.Mark::points).toList()),maximum,marks));
                }
            }
        }
        return results;
    }

    @GetMapping("/dashboard")
    Map<String,Object> dashboard(@RequestParam long classId) {
        access.requireClass(classId);
        return db.sql("""
            select (select count(*) from students where class_id=:id and active) students,
                   (select count(*) from teams where class_id=:id) teams,
                   (select count(*) from team_assessments where class_id=:id and finalized_at is not null) finalized,
                   (select count(*) from deliverables d join teams t on t.id=d.team_id where t.class_id=:id) deliverables,
                   (select count(*) from repositories r join teams t on t.id=r.team_id where t.class_id=:id) repositories,
                   (select count(*) from evidence e join teams t on t.id=e.team_id where t.class_id=:id) evidence,
                   (select count(*) from jobs j join repositories r on r.id=j.repository_id join teams t on t.id=r.team_id
                     where t.class_id=:id and j.status='FAILED') failed_jobs
            """).param("id",classId).query().singleRow();
    }
}
