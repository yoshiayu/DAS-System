package com.das.analysis;

import static com.das.ApiErrors.*;
import java.util.*;
import java.time.LocalDate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1")
class AnalysisController {
    private static final String WRITE = "hasAnyRole('ADMIN','INSTRUCTOR')";
    private final AnalysisJobs jobs;
    private final Access access;
    private final GithubClient github;
    private final JdbcClient db;
    private final AnalysisSnapshots snapshots;
    private final GithubAnalysis activity;

    AnalysisController(AnalysisJobs jobs, Access access, GithubClient github, JdbcClient db, AnalysisSnapshots snapshots, GithubAnalysis activity) {
        this.jobs = jobs;
        this.access = access;
        this.github = github;
        this.db = db;
        this.snapshots=snapshots;
        this.activity=activity;
    }

    record RepoInput(@Positive long teamId,
        @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9-]{0,38}") @NotBlank String owner,
        @Pattern(regexp="[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}") @NotBlank String repository,
        @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/-]{0,99}") @NotBlank String ref) {}
    record SourceInput(@Positive long repositoryId) {}
    record SyncInput(LocalDate from,LocalDate to,Boolean full) {}

    @GetMapping("/repositories")
    List<Map<String,Object>> repositories(@RequestParam long teamId) {
        access.requireTeam(teamId);
        return db.sql("select * from repositories where team_id=? order by id").param(teamId).query().listOfRows();
    }

    @PostMapping("/repositories")
    @PreAuthorize(WRITE)
    Map<String,Long> add(@Valid @RequestBody RepoInput input) {
        long classId = access.requireTeam(input.teamId());
        long id = db.sql("insert into repositories(team_id,owner,repo,ref) values (?,?,?,?) returning id")
            .params(input.teamId(),input.owner().toLowerCase(Locale.ROOT),input.repository().toLowerCase(Locale.ROOT),input.ref())
            .query(Long.class).single();
        access.audit(classId,"REPOSITORY_REGISTERED",Long.toString(id));
        return Map.of("id",id);
    }

    @DeleteMapping("/repositories/{repoId}")
    @PreAuthorize(WRITE)
    @Transactional
    void deleteRepository(@PathVariable long repoId) {
        long classId=access.requireTeam(jobs.repository(repoId).teamId());
        db.sql("select id from repositories where id=? for update").param(repoId).query(Long.class).optional()
            .orElseThrow(()->missing("リポジトリが見つかりません。"));
        if (db.sql("""
            select exists(select 1 from jobs where repository_id=:id)
                or exists(select 1 from issue_classifications where repository_id=:id)
            """).param("id",repoId).query(Boolean.class).single()) {
            throw conflict("同期・コード分析・Issue分類の履歴があるリポジトリは解除できません。");
        }
        db.sql("delete from repositories where id=?").param(repoId).update();
        access.audit(classId,"REPOSITORY_REMOVED",Long.toString(repoId));
    }

    @PostMapping("/repositories/{repoId}/connection-test")
    @PreAuthorize(WRITE)
    Map<String,Object> connection(@PathVariable long repoId) {
        var repository = jobs.repository(repoId);
        access.requireTeam(repository.teamId());
        try {
            var response = github.get(repository,"",Map.of());
            return Map.of("name",GithubAnalysis.text(response,"full_name"),"private",response.path("private").asBoolean());
        } catch (IllegalStateException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY,unavailable.getMessage());
        }
    }

    @GetMapping("/repositories/{repoId}/pull-requests/{number}/reviews")
    @PreAuthorize(WRITE)
    GithubAnalysis.Reviews pullReviews(@PathVariable long repoId,@PathVariable int number) {
        var repository=jobs.repository(repoId);
        access.requireTeam(repository.teamId());
        if (number<=0) throw invalid("Pull Requestの番号を指定してください。");
        try { return activity.reviews(repository,number,new SyncPeriod(null,null)); }
        catch (GithubClient.RateLimited limited) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,limited.getMessage());
        } catch (IllegalStateException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY,unavailable.getMessage());
        }
    }

    @PostMapping("/repositories/{repoId}/sync")
    @PreAuthorize(WRITE)
    Map<String,Long> sync(@PathVariable long repoId,@RequestBody(required=false) SyncInput input) {
        var period=input==null?new SyncPeriod(null,null):new SyncPeriod(input.from(),input.to());
        var parameters=period.parameters();
        if (input!=null && Boolean.TRUE.equals(input.full())) parameters.put("full",true);
        return Map.of("id",jobs.enqueue(repoId,"GITHUB",parameters));
    }

    @PostMapping("/analysis/jobs")
    @PreAuthorize(WRITE)
    Map<String,Long> analyze(@Valid @RequestBody SourceInput input) {
        return Map.of("id",jobs.enqueue(input.repositoryId(),"SOURCE",Map.of()));
    }

    @GetMapping("/analysis/jobs/{id}")
    Map<String,Object> detail(@PathVariable long id) {
        return jobs.job(id);
    }

    @GetMapping("/github/sync-status")
    List<Map<String,Object>> history(@RequestParam long repositoryId) {
        access.requireTeam(jobs.repository(repositoryId).teamId());
        return db.sql("""
            select id,kind,status,error,created_at,completed_at
            from jobs where repository_id=? order by id desc limit 50
            """).param(repositoryId).query().listOfRows();
    }

    @GetMapping("/analysis/comparison")
    List<Map<String,Object>> compare(@RequestParam long classId) {
        access.requireClass(classId);
        return snapshots.latest(classId,"SOURCE").stream().map(row->Map.<String,Object>of(
            "teamId",row.teamId(),"team",row.team(),"repository",row.repository(),"jobId",row.jobId(),"completedAt",row.at(),
            "technologies",row.result().path("technologies"),"technologyUse",row.result().path("technologyUse"),
            "languages",row.result().path("languages"),"partial",row.result().path("partial").asBoolean())).toList();
    }

    @GetMapping("/analysis/{kind}")
    Object analysis(@PathVariable String kind, @RequestParam long repositoryId) {
        if (!Set.of("source-code","languages","technologies","issues","commits","pull-requests","database","tests").contains(kind)) {
            throw missing("分析種別が見つかりません。");
        }
        return switch (kind) {
            case "issues","commits" -> latest(repositoryId,"GITHUB",kind);
            case "pull-requests" -> latest(repositoryId,"GITHUB","pullRequests");
            case "languages","technologies" -> latest(repositoryId,"SOURCE",kind);
            case "database" -> latest(repositoryId,"SOURCE","databaseFiles");
            case "tests" -> latest(repositoryId,"SOURCE","testFiles");
            default -> latest(repositoryId,"SOURCE",null);
        };
    }

    record IssueClassification(@Positive long repositoryId,@NotBlank String category) {}

    @GetMapping("/github/issue-classifications")
    List<Map<String,Object>> issueClassifications(@RequestParam long repositoryId) {
        access.requireTeam(jobs.repository(repositoryId).teamId());
        return db.sql("select issue_number,category,reviewed_at from issue_classifications where repository_id=?")
            .param(repositoryId).query().listOfRows();
    }

    @PutMapping("/github/issues/{number}/classification")
    @PreAuthorize(WRITE)
    @Transactional
    void classifyIssue(@PathVariable int number,@Valid @RequestBody IssueClassification input) {
        long classId=access.requireTeam(jobs.repository(input.repositoryId()).teamId());
        if (!IssueMetrics.CATEGORIES.contains(input.category())) throw invalid("分類を確認してください。");
        var issues=(tools.jackson.databind.JsonNode)latest(input.repositoryId(),"GITHUB","issues");
        if (issues.valueStream().noneMatch(issue->issue.path("number").asInt()==number)) throw missing("取得済みのIssueがありません。");
        db.sql("""
            insert into issue_classifications(repository_id,issue_number,category,reviewed_by) values (?,?,?,?)
            on conflict(repository_id,issue_number) do update set category=excluded.category,reviewed_by=excluded.reviewed_by,reviewed_at=now()
            """).params(input.repositoryId(),number,input.category(),access.username()).update();
        access.audit(classId,"ISSUE_CLASSIFIED",input.repositoryId()+":"+number);
    }

    @GetMapping("/github/{kind}")
    Object activity(@PathVariable String kind, @RequestParam long repositoryId) {
        return switch (kind) {
            case "issues","commits","reviews","branches","issueComments","workflows" -> latest(repositoryId,"GITHUB",kind);
            case "pull-requests" -> latest(repositoryId,"GITHUB","pullRequests");
            default -> throw missing("GitHubデータの種類が見つかりません。");
        };
    }

    private Object latest(long repositoryId,String kind,String property) {
        access.requireTeam(jobs.repository(repositoryId).teamId());
        var id = db.sql("select id from jobs where repository_id=? and kind=? and status='SUCCEEDED' order by id desc limit 1")
            .params(repositoryId,kind).query(Long.class).optional().orElseThrow(() -> missing("取得済みのデータがありません。"));
        var result = (tools.jackson.databind.JsonNode)jobs.job(id).get("result");
        return property == null ? result : result.path(property);
    }
}
