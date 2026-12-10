package com.das.analysis;

import com.puppycrawl.tools.checkstyle.Checker;
import com.puppycrawl.tools.checkstyle.DefaultConfiguration;
import com.puppycrawl.tools.checkstyle.api.AuditEvent;
import com.puppycrawl.tools.checkstyle.api.AuditListener;
import com.puppycrawl.tools.checkstyle.api.CheckstyleException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.LanguageRegistry;
import net.sourceforge.pmd.lang.document.FileId;
import org.slf4j.LoggerFactory;

final class JavaQuality {
    private static final int MAX_FILES=40;
    private static final int MAX_CHARACTERS=1_048_576;
    private static final int MAX_FINDINGS_PER_ENGINE=150;
    private static final List<String> PMD_RULES=List.of("category/java/errorprone.xml/EmptyCatchBlock",
        "category/java/errorprone.xml/EqualsNull","category/java/bestpractices.xml/AvoidPrintStackTrace",
        "category/java/bestpractices.xml/UnusedLocalVariable");
    private static final List<String> STYLE_RULES=List.of("AvoidStarImport","WhitespaceAround","NeedBraces","EmptyBlock","MethodName");

    private final Map<String,String> input=new LinkedHashMap<>();
    private int characters;
    private int skipped;

    record Finding(String engine,String path,int line,String rule,String message,String status) {}
    record Engine(int errors,boolean truncated,boolean unavailable) {}
    record Result(int selectedFiles,int skippedFiles,Map<String,Engine> engines,List<Finding> findings) {}

    void add(String path,String content) {
        if (input.size()>=MAX_FILES || characters+content.length()>MAX_CHARACTERS) {
            skipped++;
            return;
        }
        input.put(path,content);
        characters+=content.length();
    }

    Result analyze() {
        if (input.isEmpty()) return new Result(0,skipped,Map.of(),List.of());
        var findings=new ArrayList<Finding>();
        var engines=new LinkedHashMap<String,Engine>();
        engines.put("PMD",pmd(findings));
        engines.put("Checkstyle",checkstyle(findings));
        return new Result(input.size(),skipped,engines,findings);
    }

    private Engine pmd(List<Finding> findings) {
        var configuration=new PMDConfiguration();
        configuration.setThreads(1);
        configuration.setIgnoreIncrementalAnalysis(true);
        configuration.setDefaultLanguageVersion(LanguageRegistry.PMD.getLanguageById("java").getVersion("21"));
        var paths=new LinkedHashMap<String,String>();
        try (var pmd=PmdAnalysis.create(configuration)) {
            pmd.addRuleSets(pmd.newRuleSetLoader().loadFromResources(PMD_RULES));
            for (var entry:input.entrySet()) {
                String filename="Source"+paths.size()+".java";
                paths.put(filename,entry.getKey());
                pmd.files().addSourceFile(FileId.fromPathLikeString(filename),entry.getValue());
            }
            var report=pmd.performAnalysisAndCollectReport();
            report.getViolations().stream().limit(MAX_FINDINGS_PER_ENGINE).forEach(issue->findings.add(new Finding("PMD",
                paths.get(issue.getFileId().getFileName()),issue.getBeginLine(),issue.getRule().getName(),issue.getDescription(),"UNREVIEWED")));
            return new Engine(report.getProcessingErrors().size()+report.getConfigurationErrors().size(),
                report.getViolations().size()>MAX_FINDINGS_PER_ENGINE,false);
        } catch (RuntimeException failure) {
            return unavailable("PMD",failure);
        }
    }

    private Engine checkstyle(List<Finding> findings) {
        var checker=new Checker();
        var sources=new LinkedHashMap<String,String>();
        var paths=new ArrayList<Path>();
        Path directory=null;
        try {
            directory=Files.createTempDirectory("das-checkstyle-");
            for (var entry:input.entrySet()) {
                Path file=directory.resolve("Source"+paths.size()+".java");
                paths.add(file);
                Files.writeString(file,entry.getValue());
                sources.put(file.toString(),entry.getKey());
            }
            var listener=new StyleListener(sources,findings);
            checker.setModuleClassLoader(Checker.class.getClassLoader());
            var configuration=new DefaultConfiguration("Checker");
            configuration.addProperty("charset","UTF-8");
            var tree=new DefaultConfiguration("TreeWalker");
            for (String rule:STYLE_RULES) tree.addChild(new DefaultConfiguration(rule));
            configuration.addChild(tree);
            checker.configure(configuration);
            checker.addListener(listener);
            checker.process(paths.stream().map(Path::toFile).toList());
            return new Engine(listener.errors,listener.truncated,false);
        } catch (IOException | CheckstyleException | RuntimeException failure) {
            return unavailable("Checkstyle",failure);
        } finally {
            checker.destroy();
            for (Path path:paths) delete(path);
            if (directory!=null) delete(directory);
        }
    }

    private static void delete(Path path) {
        try { Files.deleteIfExists(path); }
        catch (IOException failure) { LoggerFactory.getLogger(JavaQuality.class).warn("分析用の一時ファイルを削除できませんでした。"); }
    }

    private static Engine unavailable(String engine,Exception failure) {
        LoggerFactory.getLogger(JavaQuality.class).warn("{} failed ({})",engine,failure.getClass().getSimpleName());
        return new Engine(0,false,true);
    }

    private static final class StyleListener implements AuditListener {
        private final Map<String,String> paths;
        private final List<Finding> findings;
        private int errors;
        private int violations;
        private boolean truncated;

        StyleListener(Map<String,String> paths,List<Finding> findings) {
            this.paths=paths;
            this.findings=findings;
        }

        @Override public void addError(AuditEvent event) {
            String path=paths.get(event.getFileName());
            String check=event.getSourceName();
            if (path==null || check==null || !check.endsWith("Check")) { errors++; return; }
            if (violations++>=MAX_FINDINGS_PER_ENGINE) { truncated=true; return; }
            findings.add(new Finding("Checkstyle",path,event.getLine(),check.substring(check.lastIndexOf('.')+1,check.length()-5),
                event.getMessage(),"UNREVIEWED"));
        }

        @Override public void addException(AuditEvent event,Throwable cause) { errors++; }
        @Override public void auditStarted(AuditEvent event) {}
        @Override public void auditFinished(AuditEvent event) {}
        @Override public void fileStarted(AuditEvent event) {}
        @Override public void fileFinished(AuditEvent event) {}
    }
}
