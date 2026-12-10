package com.das.analysis;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class GithubReviewTest {
    @Test
    void retainsActualDecisionAndReferenceWithoutInferringMissingPeriodData() {
        var client=mock(GithubClient.class);
        var repo=new GithubClient.Repo(1,2,"example","sample","main",null);
        var reviews=new ObjectMapper().readTree("""
            [{"user":{"login":"reviewer"},"state":"APPROVED","submitted_at":"2026-10-01T01:00:00Z","body":"確認",
              "html_url":"https://github.com/example/sample/pull/3#pullrequestreview-1"},
             {"user":{"login":"reviewer"},"state":"COMMENTED","submitted_at":"2026-10-02T01:00:00Z"}]
            """);
        when(client.pages(repo,"/pulls/3/reviews",Map.of(),3)).thenReturn(new GithubClient.Page(reviews.valueStream().toList(),true));
        var output=new GithubAnalysis(client,null,null).reviews(repo,3,new SyncPeriod(LocalDate.parse("2026-10-01"),LocalDate.parse("2026-10-01")));
        assertTrue(output.partial());
        assertEquals(1,output.reviews().size());
        assertEquals("APPROVED",output.reviews().getFirst().get("state"));
        assertEquals("確認",output.reviews().getFirst().get("summary"));
    }
}
