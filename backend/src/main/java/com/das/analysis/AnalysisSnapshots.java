package com.das.analysis;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.*;

@Service
public class AnalysisSnapshots {
    private final JdbcClient db;
    private final ObjectMapper json;

    AnalysisSnapshots(JdbcClient db,ObjectMapper json) {
        this.db=db;
        this.json=json;
    }

    public record Snapshot(long teamId,String team,String repository,long jobId,String kind,OffsetDateTime at,JsonNode result) {}

    public List<Snapshot> latest(long classId,String kind) {
        return db.sql("""
            select distinct on(r.id,j.kind) t.id team_id,t.name,r.owner||'/'||r.repo repository,
                j.id job_id,j.kind,j.completed_at,j.result::text result
            from teams t join repositories r on r.team_id=t.id join jobs j on j.repository_id=r.id
            where t.class_id=:classId and j.status='SUCCEEDED' and (:kind is null or j.kind=:kind)
            order by r.id,j.kind,j.id desc
            """).param("classId",classId).param("kind",kind,java.sql.Types.VARCHAR)
            .query((rs,n)->new Snapshot(rs.getLong("team_id"),rs.getString("name"),rs.getString("repository"),rs.getLong("job_id"),
                rs.getString("kind"),rs.getObject("completed_at",OffsetDateTime.class),json.readTree(rs.getString("result")))).list();
    }
}
