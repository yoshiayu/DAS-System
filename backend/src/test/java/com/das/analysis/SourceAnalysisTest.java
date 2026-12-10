package com.das.analysis;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SourceAnalysisTest {
    private static final String CURRENT="c".repeat(40);
    private static final String BASE="b".repeat(40);
    private static final String LATEST="a".repeat(40);
    private static final String ORIGINAL="d".repeat(40);
    private static final String REMOVED="e".repeat(40);
    private final ObjectMapper json=new ObjectMapper();

    @Test
    void analyzesChangedAndRemovedFilesAgainstBaseline() {
        var github=mock(GithubClient.class);
        var repo=new GithubClient.Repo(1,1,"owner","repo","main","initial");
        String previous="class Example {\n    void before() {}\n}\n";
        String current="class Example {\n    void after() {}\n}\n";
        String removed="class Removed {}\n";
        when(github.get(repo,"/commits",Map.of("sha","main","per_page",1))).thenReturn(
            json.readTree(commits(CURRENT)));
        when(github.get(repo,"/commits",Map.of("sha","initial","per_page",1))).thenReturn(
            json.readTree(commits(BASE)));
        when(github.get(repo,"/git/trees/"+CURRENT,Map.of("recursive","1"))).thenReturn(
            json.readTree(tree(entry("Example.java",LATEST,current)+","+entry("build/Generated.java",LATEST,current))));
        when(github.get(repo,"/git/trees/"+BASE,Map.of("recursive","1"))).thenReturn(
            json.readTree(tree(entry("Example.java",ORIGINAL,previous)+","+entry("Removed.java",REMOVED,removed))));
        when(github.get(repo,"/git/blobs/"+LATEST,Map.of())).thenReturn(json.readTree(blob(current)));
        when(github.get(repo,"/git/blobs/"+ORIGINAL,Map.of())).thenReturn(json.readTree(blob(previous)));
        when(github.get(repo,"/git/blobs/"+REMOVED,Map.of())).thenReturn(json.readTree(blob(removed)));

        var result=json.valueToTree(new SourceAnalysis(github).analyze(repo));
        assertEquals(1,result.path("excluded").asInt());
        assertEquals(BASE,result.path("baselineSha").asString());
        assertEquals(1,result.path("languages").path("Java").path("files").asInt());
        assertEquals(1,result.path("languages").path("Java").path("added").asInt());
        assertEquals(2,result.path("languages").path("Java").path("deleted").asInt());
        assertEquals(2,result.path("changes").size());
        assertFalse(result.path("partial").asBoolean());
    }

    private String entry(String path,String sha,String content) {
        return json.writeValueAsString(Map.of("type","blob","mode","100644","path",path,"sha",sha,
            "size",content.getBytes(StandardCharsets.UTF_8).length));
    }

    private String commits(String sha) {
        return json.writeValueAsString(List.of(Map.of("sha",sha,"commit",Map.of("tree",Map.of("sha",sha)))));
    }

    private String tree(String rows) {
        return "{\"truncated\":false,\"tree\":["+rows+"]}";
    }

    private String blob(String source) {
        return json.writeValueAsString(Map.of("encoding","base64","content",
            Base64.getEncoder().encodeToString(source.getBytes(StandardCharsets.UTF_8))));
    }
}
