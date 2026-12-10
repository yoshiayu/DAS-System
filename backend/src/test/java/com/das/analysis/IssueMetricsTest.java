package com.das.analysis;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;

class IssueMetricsTest {
    @Test
    void deadlinesExcludeIssuesWithoutACheckableDate() {
        var completed=issue("closed","2026-11-04","2026-11-02T02:00:00Z");
        var noDeadline=issue("closed","","2026-11-01T02:00:00Z");
        var late=issue("open","2026-10-31","");
        var metrics=IssueMetrics.summarize(List.of(completed,noDeadline,late),LocalDate.parse("2026-11-08"));
        assertEquals(Map.of("numerator",1,"denominator",1),metrics.get("onTime"));
        assertEquals(1,metrics.get("overdue"));
        assertEquals("2026-11-04",IssueMetrics.dueFromBody("## 期限\n2026/11/4"));
        assertEquals("UNCLASSIFIED",IssueMetrics.candidate("other change"));
    }

    private Map<String,Object> issue(String state,String due,String closed) {
        return Map.of("state",state,"dueDate",due,"closedAt",closed,"createdAt","2026-11-01T02:00:00Z",
            "updatedAt","2026-11-01T04:00:00Z","issueBodyChecks",Map.of("Assignees",true),"classification","BUG");
    }
}
