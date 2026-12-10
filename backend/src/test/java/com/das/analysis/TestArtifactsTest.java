package com.das.analysis;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class TestArtifactsTest {
    @Test
    void usesAggregateWithoutDoubleCountingNestedSuites() {
        var result=TestArtifacts.read("junit.xml","""
            <testsuites tests="5" failures="1" skipped="1"><testsuite tests="5" failures="1" skipped="1"/></testsuites>
            """);
        assertEquals(5,result.get("tests"));
        assertEquals(3,result.get("passed"));
    }
    @Test
    void extractsJacocoTopLevelCountersWithoutFetchingTheDtd() {
        var result=TestArtifacts.read("jacoco.xml","""
            <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
            <report><package><counter type="LINE" covered="1" missed="2"/></package>
            <counter type="LINE" covered="4" missed="3"/></report>
            """);
        assertEquals("JACOCO",result.get("type"));
        assertEquals(Map.of("LINE",Map.of("covered",4,"missed",3)),result.get("counters"));
    }
}
