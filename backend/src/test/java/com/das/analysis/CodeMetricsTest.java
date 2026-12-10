package com.das.analysis;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CodeMetricsTest {
    @Test
    void countsCodeAroundMultilineCommentsWithoutRemovingStrings() {
        assertEquals(2,CodeMetrics.lines("""
            /* Java block
               comment **/
            var url = "https://example.test"; // comment
            /* leading comment */ value = 3;
            ""","Java"));
        assertEquals(1,CodeMetrics.lines("""
            <!-- hidden
            hidden -->
            <main>visible</main>
            ""","HTML"));
    }

    @Test
    void parsesJava21AndKeepsReferenceSeparateFromImplementation() {
        assertEquals(1,CodeMetrics.javaInfo("record Sample(String name) { String value() { return name; } }").types());
        assertEquals(1,CodeMetrics.javaInfo("record Sample(String name) { String value() { return name; } }").methods());
        assertEquals("REFERENCED",CodeMetrics.technologies("Test.java","import org.junit.jupiter.api.Test;").get("JUnit"));
        assertEquals("IMPLEMENTED",CodeMetrics.technologies("Test.java","import org.junit.jupiter.api.Test;\n@Test\nvoid test(){}").get("JUnit"));
    }

    @Test
    void periodIncludesJstEndOfDayAndRejectsReverseBounds() {
        var period=new SyncPeriod(LocalDate.parse("2026-11-01"),LocalDate.parse("2026-11-01"));
        assertTrue(period.includes("2026-10-31T15:00:00Z"));
        assertTrue(period.includes("2026-11-01T14:59:59Z"));
        assertFalse(period.includes("2026-11-01T15:00:00Z"));
        assertEquals("2026-11-01T14:59:59Z",period.commits("main").get("until"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new SyncPeriod(LocalDate.parse("2026-11-01"),LocalDate.parse("2026-10-30")));
    }
}
