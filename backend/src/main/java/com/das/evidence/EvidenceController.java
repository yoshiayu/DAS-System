package com.das.evidence;

import static com.das.ApiErrors.*;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
class EvidenceController {
    private static final String WRITE = "hasAnyRole('ADMIN','INSTRUCTOR')";
    private static final Set<String> CATEGORIES = Set.of("REQUIREMENTS","PROTOTYPE","APPLICATION","SLIDES","REPOSITORY");
    private static final Set<String> STATUSES = Set.of("UNREVIEWED","SUBMITTED","INSUFFICIENT","VERIFIED","ACCESS_DENIED","NOT_SUBMITTED");
    private final JdbcClient db;
    private final Access access;

    EvidenceController(JdbcClient db, Access access) {
        this.db = db;
        this.access = access;
    }

    record EvidenceInput(@Positive long teamId, @NotBlank @Size(max=200) String title,
                         @Size(max=2000) String sourceUrl, @NotBlank @Size(max=10000) String notes) {}
    record CheckInput(@Positive long teamId, @NotBlank String rubricId, @NotBlank String status,
                      @NotNull @Size(max=4000) String note) {}
    record CheckEdit(@NotBlank String code,@NotBlank String status,@NotNull @Size(max=4000) String note) {}
    record CheckBatch(@Positive long teamId,@NotBlank String rubricId,@NotEmpty @Size(max=61) List<@NotNull @Valid CheckEdit> checks) {}

    @GetMapping("/evidence")
    List<Map<String,Object>> evidence(@RequestParam long teamId) {
        access.requireTeam(teamId);
        return db.sql("select * from assessment_evidence_catalog where team_id=? order by id desc").param(teamId).query().listOfRows();
    }

    @PostMapping("/evidence")
    @PreAuthorize(WRITE)
    @Transactional
    Map<String,Long> addEvidence(@RequestBody @Valid EvidenceInput input) {
        long classId = access.requireTeam(input.teamId());
        long id = db.sql("insert into evidence(team_id,title,source_url,notes,created_by) values (?,?,?,?,?) returning id")
            .params(input.teamId(),input.title().strip(),validUrl(input.sourceUrl()),input.notes().strip(),access.username())
            .query(Long.class).single();
        access.audit(classId,"EVIDENCE_CREATED",Long.toString(id));
        return Map.of("id",id);
    }

    @DeleteMapping("/evidence/{id}")
    @PreAuthorize(WRITE)
    @Transactional
    void deleteEvidence(@PathVariable long id) {
        long teamId=db.sql("select team_id from evidence where id=?").param(id).query(Long.class).optional()
            .orElseThrow(()->missing("評価証拠が見つかりません。"));
        long classId=lockTeam(teamId);
        boolean linked=db.sql("select deliverable_id is not null from evidence where id=?").param(id).query(Boolean.class).optional()
            .orElseThrow(()->missing("評価証拠が見つかりません。"));
        if (linked) throw conflict("提出物から登録された評価証拠です。提出物一覧から操作してください。");
        requireUnusedEvidence(teamId,id);
        db.sql("delete from evidence where id=?").param(id).update();
        access.audit(classId,"EVIDENCE_DELETED",Long.toString(id));
    }

    @GetMapping("/deliverables")
    List<Map<String,Object>> deliverables(@RequestParam long teamId) {
        access.requireTeam(teamId);
        return db.sql("""
            select id, category, title, source_url, submitted_at, file_name from deliverables
            where team_id=? order by category
            """).param(teamId).query().listOfRows();
    }

    @PostMapping(path="/deliverables", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(WRITE)
    @Transactional
    Map<String,Long> saveDeliverable(@RequestParam long teamId, @RequestParam String category,
            @RequestParam String title, @RequestParam(required=false) String sourceUrl,
            @RequestParam(required=false) OffsetDateTime submittedAt,
            @RequestParam(required=false) MultipartFile file) throws java.io.IOException {
        long classId = lockTeam(teamId);
        if (!CATEGORIES.contains(category) || title.isBlank() || title.length()>200) throw invalid("提出物区分または名称が不正です。");
        String url = validUrl(sourceUrl);
        byte[] bytes = file == null || file.isEmpty() ? null : file.getBytes();
        String filename = bytes == null ? null : validFile(file.getOriginalFilename(),bytes);
        if (bytes == null && url == null) throw invalid("ファイルまたは参照URLを指定してください。");
        long id = db.sql("""
            insert into deliverables(team_id,category,title,source_url,submitted_at,file_name,file_content)
            values (?,?,?,?,?,?,?) on conflict(team_id,category) do update set title=excluded.title,
            source_url=excluded.source_url,submitted_at=excluded.submitted_at,file_name=excluded.file_name,
            file_content=excluded.file_content returning id
            """).params(teamId,category,title.strip(),url,submittedAt,filename,bytes).query(Long.class).single();
        db.sql("""
            insert into evidence(team_id,title,notes,deliverable_id) values (?,?,'提出物を参照',?)
            on conflict(deliverable_id) do nothing
            """).params(teamId,title.strip(),id).update();
        access.audit(classId,"DELIVERABLE_SAVED",Long.toString(id));
        return Map.of("id",id);
    }

    @DeleteMapping("/deliverables/{id}")
    @PreAuthorize(WRITE)
    @Transactional
    void deleteDeliverable(@PathVariable long id) {
        long teamId=db.sql("select team_id from deliverables where id=?").param(id).query(Long.class).optional()
            .orElseThrow(()->missing("提出物が見つかりません。"));
        long classId=lockTeam(teamId);
        db.sql("select id from deliverables where id=?").param(id).query(Long.class).optional()
            .orElseThrow(()->missing("提出物が見つかりません。"));
        var evidenceId=db.sql("select id from evidence where deliverable_id=?").param(id).query(Long.class).optional();
        if (evidenceId.isPresent()) requireUnusedEvidence(teamId,evidenceId.get());
        db.sql("delete from evidence where deliverable_id=?").param(id).update();
        db.sql("delete from deliverables where id=?").param(id).update();
        access.audit(classId,"DELIVERABLE_DELETED",Long.toString(id));
    }

    private long lockTeam(long teamId) {
        long classId=access.requireTeam(teamId);
        db.sql("select id from teams where id=? for update").param(teamId).query(Long.class).optional()
            .orElseThrow(()->missing("チームが見つかりません。"));
        return classId;
    }

    private void requireUnusedEvidence(long teamId,long id) {
        if (db.sql("""
            select exists(select 1 from assessment_items where team_id=:team and evidence_id=:id)
                or exists(select 1 from ai_jobs where team_id=:team and evidence_ids @> jsonb_build_array(cast(:id as bigint)))
                or exists(select 1 from ai_results where team_id=:team
                    and result->'evidenceIds' @> jsonb_build_array(cast(:id as bigint)))
                or exists(select 1 from audit_logs where action='ASSESSMENT_FINALIZED' and subject=:subject
                    and detail->'marks' @> jsonb_build_array(jsonb_build_object('evidenceId',cast(:id as bigint))))
            """).param("team",teamId).param("id",id).param("subject",Long.toString(teamId)).query(Boolean.class).single()) {
            throw conflict("評価またはAI分析で使用した証拠は削除できません。下書きの評価だけで使用している場合は、証拠の選択を解除して保存してください。");
        }
    }

    @GetMapping("/deliverables/{id}/download")
    ResponseEntity<byte[]> download(@PathVariable long id) {
        long team = db.sql("select team_id from deliverables where id=?").param(id).query(Long.class)
            .optional().orElseThrow(() -> missing("提出物がありません。"));
        access.requireTeam(team);
        var row = db.sql("select file_name,file_content from deliverables where id=?").param(id).query().singleRow();
        if (row.get("file_content")==null) throw missing("添付ファイルがありません。");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
            .headers(headers -> headers.setContentDisposition(ContentDisposition.attachment()
                .filename((String)row.get("file_name"),java.nio.charset.StandardCharsets.UTF_8).build()))
            .body((byte[])row.get("file_content"));
    }

    record ContentReview(DocumentText.Result document,List<Map<String,Object>> matches) {}

    @GetMapping("/deliverables/{id}/content-review")
    ContentReview reviewContent(@PathVariable long id,@RequestParam String rubricId) {
        long team=db.sql("select team_id from deliverables where id=?").param(id).query(Long.class)
            .optional().orElseThrow(()->missing("提出物がありません。"));
        requireRubric(access.requireTeam(team),rubricId);
        var file=db.sql("select file_name,file_content,category from deliverables where id=?").param(id).query().singleRow();
        if (file.get("file_content") instanceof byte[] bytes && bytes.length>5*1024*1024) {
            return new ContentReview(new DocumentText.Result("TOO_LARGE","",false),List.of());
        }
        DocumentText.Result result;
        try {
            result=DocumentText.read((String)file.get("file_name"),(byte[])file.get("file_content"));
        } catch(java.io.IOException | RuntimeException unreadable) {
            return new ContentReview(new DocumentText.Result("UNREADABLE","",false),List.of());
        }
        if (!result.status().equals("EXTRACTED")) return new ContentReview(result,List.of());
        String contents=DocumentText.lookupKey(result.text());
        List<Map<String,Object>> matches=db.sql("""
            select code,name from checklist_items where rubric_id=? and category=? order by position
            """).params(rubricId,file.get("category")).query().listOfRows().stream()
            .filter(item->contents.contains(DocumentText.lookupKey((String)item.get("name")))).toList();
        return new ContentReview(result,matches);
    }

    @GetMapping("/deliverable-checks")
    List<Map<String,Object>> checks(@RequestParam long teamId, @RequestParam String rubricId) {
        long classId = access.requireTeam(teamId);
        requireRubric(classId,rubricId);
        return db.sql("""
            select c.code,c.category,c.name,c.description,c.due_date,c.source_page,
            to_char(c.due_date + time '23:59','YYYY/MM/DD HH24:MI') due_label,
            coalesce(d.status,'UNREVIEWED') status,coalesce(d.note,'') note,
            coalesce(f.submitted_at,statement_timestamp()) >= ((c.due_date+1)::timestamp at time zone 'Asia/Tokyo') overdue
            from checklist_items c left join deliverable_checks d on d.rubric_id=c.rubric_id and d.item_code=c.code and d.team_id=:team
            left join deliverables f on f.team_id=:team and f.category=c.category
            where c.rubric_id=:rubric order by c.source_page, c.category desc, c.position
            """).param("rubric",rubricId).param("team",teamId).query().listOfRows();
    }

    @PutMapping("/deliverable-checks/{code}")
    @PreAuthorize(WRITE)
    @Transactional
    void saveCheck(@PathVariable String code, @RequestBody @Valid CheckInput input) {
        saveChecks(new CheckBatch(input.teamId(),input.rubricId(),List.of(new CheckEdit(code,input.status(),input.note()))));
    }

    @PutMapping("/deliverable-checks/batch")
    @PreAuthorize(WRITE)
    @Transactional
    void saveChecks(@RequestBody @Valid CheckBatch input) {
        long classId=access.requireTeam(input.teamId());
        requireRubric(classId,input.rubricId());
        var codes=input.checks().stream().map(CheckEdit::code).toList();
        if (new HashSet<>(codes).size()!=codes.size() || input.checks().stream().anyMatch(row->!STATUSES.contains(row.status())))
            throw invalid("チェック項目の重複または確認状態の誤りがあります。");
        long known=db.sql("select count(*) from checklist_items where rubric_id=:rubric and code in (:codes)")
            .param("rubric",input.rubricId()).param("codes",codes).query(Long.class).single();
        if (known!=codes.size()) throw invalid("指定された評価基準に含まれないチェック項目があります。");
        for (var row:input.checks().stream().sorted(Comparator.comparing(CheckEdit::code)).toList()) {
            db.sql("""
                insert into deliverable_checks(team_id,rubric_id,item_code,status,note) values (?,?,?,?,?)
                on conflict(team_id,rubric_id,item_code) do update set status=excluded.status,note=excluded.note
                """).params(input.teamId(),input.rubricId(),row.code(),row.status(),row.note()).update();
        }
        access.audit(classId,"CHECKLIST_UPDATED",String.join(",",codes));
    }

    private void requireRubric(long classId, String rubricId) {
        if (!db.sql("select exists(select 1 from evaluation_sessions where class_id=? and rubric_id=?)")
                .params(classId,rubricId).query(Boolean.class).single()) throw missing("評価基準が割り当てられていません。");
    }

    private String validUrl(String value) {
        if (value == null || value.isBlank()) return null;
        if (value.length()>2000) throw invalid("参照URLが長すぎます。");
        try {
            URI uri = URI.create(value);
            if (Set.of("https","http").contains(Objects.toString(uri.getScheme(),"")) && uri.getHost()!=null && uri.getUserInfo()==null) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            // Report invalid input consistently.
        }
        throw invalid("参照URLはHTTPまたはHTTPSのURLを指定してください。");
    }

    private String validFile(String filename, byte[] content) {
        if (filename == null || filename.length()>200 || filename.matches(".*[\\\\/\\p{Cntrl}].*")) {
            throw invalid("添付ファイル名が不正です。");
        }
        String extension = filename.substring(filename.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        if (!Set.of("pdf","doc","docx","xls","xlsx","ppt","pptx","md","txt","png","jpg","jpeg","webp").contains(extension)
            || content.length>10*1024*1024) throw invalid("登録できないファイル形式または容量です。");
        byte[] prefix = switch (extension) {
            case "pdf" -> "%PDF-".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            case "docx","xlsx","pptx" -> new byte[]{'P','K',3,4};
            case "doc","xls","ppt" -> new byte[]{(byte)0xd0,(byte)0xcf,0x11,(byte)0xe0};
            case "png" -> new byte[]{(byte)0x89,'P','N','G',13,10,26,10};
            case "jpg","jpeg" -> new byte[]{(byte)0xff,(byte)0xd8,(byte)0xff};
            case "webp" -> new byte[]{'R','I','F','F'};
            default -> new byte[0];
        };
        if (content.length<prefix.length || !Arrays.equals(prefix,Arrays.copyOf(content,prefix.length))) {
            throw invalid("ファイルの内容が拡張子と一致しません。");
        }
        return filename;
    }
}
