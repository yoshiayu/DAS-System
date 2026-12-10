package com.das.analysis;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class JavaQualityTest {
    @Test
    void parsesJava21AndKeepsOriginalRepositoryPathForBothEngines() {
        String path="src/main/java/サンプル.java";
        var analysis=new JavaQuality();
        analysis.add(path,"""
            import java.util.*;
            class Example {
              String render(Object source) {
                try {
                  return switch (source) {
                    case Integer count -> count.toString();
                    default -> "";
                  };
                } catch (RuntimeException exception) {
                }
                return "";
              }
            }
            """);
        var result=analysis.analyze();
        assertEquals(1,result.selectedFiles());
        assertEquals(new JavaQuality.Engine(0,false,false),result.engines().get("PMD"));
        assertEquals(new JavaQuality.Engine(0,false,false),result.engines().get("Checkstyle"));
        assertTrue(result.findings().stream().anyMatch(finding->finding.engine().equals("PMD") && finding.rule().equals("EmptyCatchBlock")));
        assertTrue(result.findings().stream().anyMatch(finding->finding.engine().equals("Checkstyle") && finding.rule().equals("AvoidStarImport")));
        assertTrue(result.findings().stream().allMatch(finding->path.equals(finding.path()) && finding.line()>0));
    }
}
