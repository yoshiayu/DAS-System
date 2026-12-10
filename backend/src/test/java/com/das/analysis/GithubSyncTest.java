package com.das.analysis;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class GithubSyncTest {
    private static final String BASE="a".repeat(40);
    private static final String HEAD="b".repeat(40);
    private static final String SINCE="2026-12-01T04:59:00Z";
    private final GithubClient github=mock(GithubClient.class);
    private final JdbcClient db=mock(JdbcClient.class,RETURNS_DEEP_STUBS);
    private final ObjectMapper json=new ObjectMapper();
    private final GithubClient.Repo repo=new GithubClient.Repo(1,2,"example","sample","main",null);

    @Test
    void mergesIssueChangesAndFastForwardCommitsWithoutDuplicatingHistoricalRows() {
        common();
        when(github.pages(repo,"/issues",issueFilters(),5)).thenReturn(page("""
            [{"number":4,"title":"Updated","state":"closed"},{"number":8,"title":"New","state":"open"}]
            """));
        when(github.get(repo,compare(),Map.of("per_page",100))).thenReturn(json.valueToTree(Map.of(
            "status","ahead","behind_by",0,"total_commits",1,"commits",List.of(Map.of("sha",HEAD)))));
        var result=run();
        assertEquals("INCREMENTAL",result.path("syncMode").asString());
        assertEquals("INCREMENTAL",result.path("commitSyncMode").asString());
        assertEquals(List.of(4,8,10),result.path("issues").valueStream().map(row->row.path("number").asInt()).toList());
        assertEquals("closed",result.path("issues").path(0).path("state").asString());
        assertEquals(0,result.path("issueComments").size());
        assertEquals("COMPLETE",result.path("workflows").path("status").asString());
        assertEquals("success",result.path("workflows").path("rows").path(0).path("conclusion").asString());
        assertEquals(List.of(HEAD,BASE),result.path("commits").valueStream().map(row->row.path("sha").asString()).toList());
        verify(github,never()).pages(eq(repo),eq("/commits"),anyMap(),anyInt());
    }

    @Test
    void replacesCommitHistoryAfterForcePush() {
        common();
        when(github.pages(repo,"/issues",issueFilters(),5)).thenReturn(page("[]"));
        when(github.get(repo,compare(),Map.of("per_page",100))).thenReturn(json.readTree("{\"status\":\"diverged\"}"));
        when(github.pages(repo,"/commits",Map.of("sha",HEAD),5)).thenReturn(page("[{\"sha\":\""+HEAD+"\"}]"));
        var result=run();
        assertEquals("FULL",result.path("commitSyncMode").asString());
        assertEquals(List.of(HEAD),result.path("commits").valueStream().map(row->row.path("sha").asString()).toList());
        assertEquals(2,result.path("issues").size());
    }

    @Test
    @EnabledIfEnvironmentVariable(named="DAS_TEST_ACTIONS_LIVE",matches="1")
    void readsActualWorkflowResultsFromPublicGithub() {
        var client=new GithubClient(json,"");
        var project=new GithubClient.Repo(1,2,"microsoft","vscode","main",null);
        var workflows=new GithubAnalysis(client,null,json).workflows(project,new SyncPeriod(null,null));
        assertTrue(List.of("COMPLETE","PARTIAL").contains(workflows.status()),workflows.status());
        assertFalse(workflows.rows().isEmpty());
        assertTrue(workflows.rows().stream().anyMatch(run->run.status().equals("completed") && !run.conclusion().isBlank() &&
            run.sha().matches("[a-f0-9]{40}") && run.url().startsWith("https://github.com/microsoft/vscode/actions/runs/")));
        System.out.println("公開GitHub Actions: "+workflows.rows().size()+" 件、取得状態 "+workflows.status());
    }

    private void common() {
        when(github.get(repo,"",Map.of())).thenReturn(json.readTree("{\"full_name\":\"example/sample\"}"));
        when(github.get(repo,"/commits",Map.of("sha","main","per_page",1))).thenReturn(json.readTree("[{\"sha\":\""+HEAD+"\"}]"));
        when(github.pages(eq(repo),eq("/pulls"),anyMap(),eq(3))).thenReturn(page("[]"));
        when(github.pages(repo,"/branches",Map.of(),2)).thenReturn(page("[]"));
        when(github.get(repo,"/actions/runs",Map.of("per_page",30,"page",1))).thenReturn(json.readTree("""
            {"total_count":1,"workflow_runs":[{"id":42,"name":"CI","status":"completed","conclusion":"success"}]}
            """));
    }

    private JsonNode run() {
        var previous=json.readTree("""
            {"commitRef":"main","commitHead":"%s","issueWatermark":"2026-12-01T05:00:00Z","period":{},
             "partialDetails":{"issues":false,"commits":false,"issueComments":false},
             "issues":[{"number":4,"title":"Old","state":"open","issueBodyChecks":{}},
                {"number":10,"title":"Unchanged","state":"open","issueBodyChecks":{}}],
             "issueComments":[{"issue":4,"url":"old-comment"}],"commits":[{"sha":"%s"}]}
            """.formatted(BASE,BASE));
        return json.valueToTree(new GithubAnalysis(github,db,json).sync(repo,new SyncPeriod(null,null),previous));
    }

    private String compare() { return "/compare/"+BASE+"..."+HEAD; }
    private Map<String,String> issueFilters() { return Map.of("state","all","sort","updated","direction","desc","since",SINCE); }
    private GithubClient.Page page(String value) { return new GithubClient.Page(json.readTree(value).valueStream().toList(),false); }
}
