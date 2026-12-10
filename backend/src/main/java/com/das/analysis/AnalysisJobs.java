package com.das.analysis;

import static com.das.ApiErrors.*;
import java.util.*;
import com.das.auth.Access;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
class AnalysisJobs {
    private final JdbcClient db;
    private final GithubAnalysis activity;
    private final SourceAnalysis source;
    private final Access access;
    private final ObjectMapper json;

    AnalysisJobs(JdbcClient db, GithubAnalysis activity, SourceAnalysis source, Access access, ObjectMapper json) {
        this.db = db;
        this.activity = activity;
        this.source = source;
        this.access = access;
        this.json = json;
    }

    GithubClient.Repo repository(long id) {
        return db.sql("""
            select r.id,r.team_id,r.owner,r.repo,r.ref,t.baseline_ref from repositories r
            join teams t on t.id=r.team_id where r.id=?
            """).param(id).query((rs,n) -> new GithubClient.Repo(rs.getLong(1),rs.getLong(2),rs.getString(3),
                rs.getString(4),rs.getString(5),rs.getString(6))).optional()
            .orElseThrow(() -> missing("リポジトリが見つかりません。"));
    }

    long enqueue(long repoId,String kind,Map<String,Object> parameters) {
        long classId = access.requireTeam(repository(repoId).teamId());
        var id = db.sql("""
            insert into jobs(repository_id,kind,parameters) values (?,?,?::jsonb)
            on conflict do nothing returning id
            """).params(repoId,kind,json.writeValueAsString(parameters)).query(Long.class).optional()
            .orElseThrow(() -> conflict("同じ分析が処理中です。"));
        access.audit(classId,"ANALYSIS_QUEUED",Long.toString(id));
        return id;
    }

    Map<String,Object> job(long id) {
        var result = db.sql("""
            select id,repository_id,kind,status,created_at,started_at,completed_at,next_attempt_at,result::text result,error
            from jobs where id=?
            """).param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> missing("分析ジョブがありません。"));
        access.requireTeam(repository((long)result.get("repository_id")).teamId());
        if (result.get("result") instanceof String content) result.put("result",json.readTree(content));
        return result;
    }

    private java.time.LocalDate date(String value) {
        return value.isEmpty()?null:java.time.LocalDate.parse(value);
    }

    @Scheduled(fixedDelay=2000)
    public void runNext() {
        db.sql("""
            update jobs set status='FAILED',completed_at=now(),error='処理が中断されました。再実行してください。'
            where status='RUNNING' and started_at<now()-interval '1 hour'
            """).update();
        var job = db.sql("""
            update jobs set status='RUNNING',started_at=now(),attempts=attempts+1,error=null where id=(
                select id from jobs where status='PENDING' and next_attempt_at<=now() order by id limit 1 for update skip locked
            ) returning id,repository_id,kind,attempts,parameters::text parameters
            """).query().listOfRows().stream().findFirst();
        if (job.isEmpty()) return;
        var record = job.get();
        long id = (long)record.get("id");
        try {
            var repository = repository((long)record.get("repository_id"));
            var parameters=json.readTree((String)record.get("parameters"));
            var period=new SyncPeriod(date(parameters.path("from").asString("")),date(parameters.path("to").asString("")));
            var output = "GITHUB".equals(record.get("kind")) ? activity.sync(repository,period,
                parameters.path("full").asBoolean() ? null : previousActivity(repository.id(),id)) : source.analyze(repository);
            db.sql("update jobs set status='SUCCEEDED',result=?::jsonb,completed_at=now() where id=? and status='RUNNING'")
                .params(json.writeValueAsString(output),id).update();
        } catch (GithubClient.RateLimited limited) {
            if ((int)record.get("attempts")>=3) {
                db.sql("update jobs set status='FAILED',error=?,completed_at=now() where id=? and status='RUNNING'")
                    .params(limited.getMessage(),id).update();
            } else {
                db.sql("update jobs set status='PENDING',error=?,next_attempt_at=? where id=? and status='RUNNING'")
                    .params(limited.getMessage(),limited.retryAt().atOffset(java.time.ZoneOffset.UTC),id).update();
            }
        } catch (RuntimeException failure) {
            String message = failure instanceof IllegalStateException ? failure.getMessage() : "分析を完了できませんでした。";
            LoggerFactory.getLogger(AnalysisJobs.class).warn("Analysis job {} failed ({})",id,failure.getClass().getSimpleName());
            db.sql("update jobs set status='FAILED',error=?,completed_at=now() where id=? and status='RUNNING'")
                .params(message,id).update();
        }
    }

    private tools.jackson.databind.JsonNode previousActivity(long repositoryId,long currentJobId) {
        return db.sql("""
            select result::text from jobs where repository_id=? and id<? and kind='GITHUB' and status='SUCCEEDED'
                and not jsonb_exists(parameters,'from') and not jsonb_exists(parameters,'to')
            order by id desc limit 1
            """).params(repositoryId,currentJobId).query(String.class).optional().map(json::readTree).orElse(null);
    }
}
