package com.das.ai;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AiJobsTest {
    @Test
    void retainsValidatedReferencesWithoutDuplicates() {
        var suggestion=AiJobs.validate(new AiJobs.Suggestion("A"," 根拠に対応する理由 ",List.of(2L,2L)),Set.of(1L,2L));
        assertEquals(List.of(2L),suggestion.evidenceIds());
        assertEquals("根拠に対応する理由",suggestion.reason());
    }

    @Test
    void rejectsInventedEvidenceAndUnsupportedGrades() {
        assertThrows(IllegalArgumentException.class,()->AiJobs.validate(new AiJobs.Suggestion("S","説明",List.of(3L)),Set.of(1L)));
        assertThrows(IllegalArgumentException.class,()->AiJobs.validate(new AiJobs.Suggestion("A+","説明",List.of(1L)),Set.of(1L)));
        assertNull(AiJobs.validate(new AiJobs.Suggestion(null,"根拠不足",List.of(1L)),Set.of(1L)).grade());
    }
}
