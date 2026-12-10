package com.das.analysis;

import static com.das.analysis.GithubAnalysis.text;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.eclipse.jgit.diff.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

@Component
class SourceAnalysis {
    private static final Map<String,String> LANGUAGES = Map.ofEntries(
        Map.entry("java","Java"),Map.entry("kt","Kotlin"),Map.entry("ts","TypeScript"),Map.entry("tsx","TypeScript"),
        Map.entry("js","JavaScript"),Map.entry("jsx","JavaScript"),Map.entry("py","Python"),Map.entry("sql","SQL"),
        Map.entry("html","HTML"),Map.entry("css","CSS"),Map.entry("scss","SCSS"),Map.entry("vue","Vue"),
        Map.entry("go","Go"),Map.entry("rb","Ruby"),Map.entry("php","PHP"),Map.entry("rs","Rust"),Map.entry("cs","C#"));
    private static final Set<String> EXCLUDED = Set.of("node_modules","vendor","dist","build","target",".next",".git","coverage","generated",".gradle");
    private static final Set<String> MANIFESTS = Set.of("package.json","pom.xml","build.gradle","build.gradle.kts","requirements.txt","pyproject.toml");
    private static final Map<String,String> TECHNOLOGIES = Map.ofEntries(
        Map.entry("spring-boot","Spring Boot"),Map.entry("next","Next.js"),Map.entry("react","React"),
        Map.entry("vue","Vue.js"),Map.entry("postgresql","PostgreSQL"),Map.entry("flyway","Flyway"),
        Map.entry("junit","JUnit"),Map.entry("playwright","Playwright"),Map.entry("tailwindcss","Tailwind CSS"),
        Map.entry("echarts","Apache ECharts"),Map.entry("django","Django"),Map.entry("fastapi","FastAPI"),
        Map.entry("spring-security","Spring Security"),Map.entry("spring-webmvc","Spring MVC"),
        Map.entry("spring-boot-starter-web","Spring MVC"),Map.entry("spring-boot-starter-data-jpa","Spring Data JPA"),
        Map.entry("spring-boot-starter-security","Spring Security"),Map.entry("hibernate","Hibernate"),
        Map.entry("thymeleaf","Thymeleaf"),Map.entry("bootstrap","Bootstrap"),Map.entry("mockito","Mockito"),
        Map.entry("liquibase","Liquibase"));
    private final GithubClient github;
    private final GithubArchive archive;

    @Autowired
    SourceAnalysis(GithubClient github,GithubArchive archive) {
        this.github=github;
        this.archive=archive;
    }

    SourceAnalysis(GithubClient github) { this(github,null); }

    private record File(String sha,long size,byte[] content) {}
    private record TechnologyEvidence(String state,String path) {}
    private record SourceFile(String path,String language,int codeLines,int javaMethods,int javaTypes,int parseErrors,
                              boolean test,boolean database,boolean changed) {}
    private record Tree(Map<String,File> files,boolean partial,String sha,String method) {}
    private record Metrics(int files,int codeLines,int added,int deleted,int testFiles,int javaMethods,int sqlMigrations) {
        Metrics append(int code,int newLines,int oldLines,boolean test,int methods,boolean migration) {
            return new Metrics(files+1,codeLines+code,added+newLines,deleted+oldLines,
                testFiles+(test?1:0),javaMethods+methods,sqlMigrations+(migration?1:0));
        }
    }

    Map<String,Object> analyze(GithubClient.Repo repo) {
        Tree current = tree(repo,repo.ref());
        Tree old = repo.baseline()==null ? new Tree(Map.of(),false,"","NONE") : tree(repo,repo.baseline());
        var combined = new TreeSet<>(current.files().keySet());
        combined.addAll(old.files().keySet());
        var languages = new TreeMap<String,Metrics>();
        var technologies = new TreeMap<String,Set<String>>();
        var technologyUse = new TreeMap<String,List<TechnologyEvidence>>();
        var inventory = new ArrayList<SourceFile>();
        var quality=new ArrayList<Map<String,Object>>();
        var javaQuality=new JavaQuality();
        var architecture=new TreeMap<String,List<String>>();
        var schema=new ArrayList<Map<String,Object>>();
        var testResults=new ArrayList<Map<String,Object>>();
        var changes = new ArrayList<Map<String,Object>>();
        var blobCache = new HashMap<String,byte[]>();
        boolean partial = current.partial() || old.partial();
        int skipped = 0;
        int excluded = 0;
        for (String path : combined) {
            String language = language(path);
            boolean manifest = MANIFESTS.contains(path.substring(path.lastIndexOf('/')+1));
            boolean testArtifact=TestArtifacts.matches(path);
            if (!selected(path)) {
                excluded++;
                continue;
            }
            File before = old.files().get(path);
            File after = current.files().get(path);
            if (skipped(after) || skipped(before) || blobCache.size() >= 120) {
                partial = true;
                skipped++;
                continue;
            }
            byte[] source = load(repo,after,blobCache);
            byte[] original = load(repo,before,blobCache);
            if (RawText.isBinary(source) || RawText.isBinary(original)) {
                excluded++;
                continue;
            }
            int added = 0;
            int deleted = 0;
            var edits = new HistogramDiff().diff(RawTextComparator.DEFAULT,new RawText(original),new RawText(source));
            for (Edit edit : edits) {
                added += edit.getLengthB();
                deleted += edit.getLengthA();
            }
            if (added>0 || deleted>0) changes.add(Map.of("path",path,"language",Objects.toString(language,"設定"),"added",added,"deleted",deleted,
                "kind",before==null?"ADDED":after==null?"DELETED":"MODIFIED"));
            String contents=new String(source,StandardCharsets.UTF_8);
            if (after!=null) {
                if (manifest) {
                    detect(path,source,technologies).forEach(name->technologyUse
                        .computeIfAbsent(name,key->new ArrayList<>()).add(new TechnologyEvidence("DECLARED",path)));
                }
                CodeMetrics.technologies(path,contents).forEach((name,state)->technologyUse
                    .computeIfAbsent(name,key->new ArrayList<>()).add(new TechnologyEvidence(state,path)));
                if (testArtifact) testResults.add(TestArtifacts.read(path,contents));
                if ("SQL".equals(language)) schema.add(Map.of("path",path,"ddl",CodeMetrics.databaseInfo(contents)));
            }
            if (language==null) continue;
            int code=CodeMetrics.lines(contents,language);
            var java=language.equals("Java")?CodeMetrics.javaInfo(contents):new CodeMetrics.JavaInfo(0,0,0);
            boolean isTest = path.matches("(?i).*(?:src/test/|__tests__/|\\.test\\.|\\.spec\\.|Test\\.java$).*");
            boolean migration = language.equals("SQL") && path.contains("db/migration/");
            if (after!=null) {
                if (language.equals("Java")) javaQuality.add(path,contents);
                for (var layer:java.layers()) architecture.computeIfAbsent(layer,key->new ArrayList<>()).add(path);
                for (var observation:java.observations()) quality.add(Map.of("path",path,"line",observation.line(),
                    "rule",observation.rule(),"message",observation.message(),"status","UNREVIEWED"));
            }
            if (after!=null) inventory.add(new SourceFile(path,language,code,java.methods(),java.types(),java.parseErrors(),isTest,
                language.equals("SQL")||path.contains("/repository/")||path.contains("/entity/"),added>0||deleted>0));
            final int addedLines = added;
            final int deletedLines = deleted;
            languages.compute(language,(key,value) -> {
                Metrics metrics = value == null ? new Metrics(0,0,0,0,0,0,0) : value;
                if (after == null) return new Metrics(metrics.files(),metrics.codeLines(),metrics.added(),
                    metrics.deleted()+deletedLines,metrics.testFiles(),metrics.javaMethods(),metrics.sqlMigrations());
                return metrics.append(code,addedLines,deletedLines,isTest,java.methods(),migration);
            });
        }
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("ref",repo.ref());
        result.put("commitSha",current.sha());
        result.put("downloadMethod",current.method());
        result.put("baselineDownloadMethod",old.method());
        result.put("baseline",Objects.toString(repo.baseline(),""));
        result.put("baselineSha",old.sha());
        result.put("partial",partial);
        result.put("skipped",skipped);
        result.put("excluded",excluded);
        result.put("languages",languages);
        result.put("technologies",technologies);
        result.put("technologyUse",technologyUse);
        result.put("inventory",inventory);
        result.put("testFiles",inventory.stream().filter(SourceFile::test).toList());
        result.put("databaseFiles",inventory.stream().filter(SourceFile::database).toList());
        result.put("exclusionRules",new TreeSet<>(EXCLUDED));
        result.put("architecture",architecture);
        result.put("quality",quality);
        result.put("javaQuality",javaQuality.analyze());
        result.put("schema",schema);
        result.put("testResults",testResults);
        result.put("changes",changes);
        return result;
    }

    private Tree tree(GithubClient.Repo repo,String ref) {
        if (archive!=null) {
            var available=archive.load(repo,ref,this::selected);
            if (available.isPresent()) {
                var zip=available.get();
                var files=new HashMap<String,File>();
                zip.files().forEach((path,file)->files.put(path,new File("",file.size(),file.content())));
                return new Tree(files,zip.partial(),zip.commit(),"PUBLIC_ZIP");
            }
        }
        JsonNode commit = github.get(repo,"/commits",Map.of("sha",ref,"per_page",1));
        if (!commit.isArray() || commit.isEmpty()) throw new IllegalStateException("参照先のコミットを取得できません。");
        String treeSha = text(commit.get(0).path("commit").path("tree"),"sha");
        if (!treeSha.matches("[a-f0-9]{40,64}")) throw new IllegalStateException("Gitツリーの参照が不正です。");
        var tree = github.get(repo,"/git/trees/"+treeSha,Map.of("recursive","1"));
        var files = new HashMap<String,File>();
        for (JsonNode row : tree.path("tree")) {
            String sha = text(row,"sha");
            if (text(row,"type").equals("blob") && !text(row,"mode").equals("120000") && sha.matches("[a-f0-9]{40,64}")) {
                files.put(text(row,"path"),new File(sha,row.path("size").asLong(),null));
            }
        }
        return new Tree(files,tree.path("truncated").asBoolean(),text(commit.get(0),"sha"),"GITHUB_REST");
    }

    private static boolean skipped(File file) {
        return file!=null && (file.size()>256*1024 || file.sha().isEmpty() && file.content()==null);
    }

    private byte[] load(GithubClient.Repo repo, File file, Map<String,byte[]> cache) {
        if (file==null) return new byte[0];
        if (file.content()!=null) return file.content();
        return cache.computeIfAbsent(file.sha(),sha -> {
            var blob = github.get(repo,"/git/blobs/"+sha,Map.of());
            byte[] result = Base64.getMimeDecoder().decode(text(blob,"content"));
            if (!text(blob,"encoding").equals("base64") || result.length!=file.size()) {
                throw new IllegalStateException("Git blobを読み取れません。");
            }
            return result;
        });
    }

    private Set<String> detect(String path,byte[] content,Map<String,Set<String>> technologies) {
        var detected=new TreeSet<String>();
        String manifest = new String(content,StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        for (var entry : TECHNOLOGIES.entrySet()) {
            Pattern token = Pattern.compile("(?<![a-z0-9_-])"+Pattern.quote(entry.getKey())+"(?![a-z0-9_])");
            if (token.matcher(manifest).find()) {
                technologies.computeIfAbsent(entry.getValue(),ignored -> new TreeSet<>()).add(path);
                detected.add(entry.getValue());
            }
        }
        return detected;
    }

    private boolean selected(String path) {
        boolean configuration=path.endsWith("Dockerfile")||path.endsWith("compose.yaml")||path.endsWith("docker-compose.yml")
            ||path.startsWith(".github/workflows/")||path.matches(".*application[^/]*\\.(?:properties|ya?ml)$");
        return !excluded(path)&&(configuration||MANIFESTS.contains(path.substring(path.lastIndexOf('/')+1))
            ||TestArtifacts.matches(path)||language(path)!=null);
    }

    private String language(String path) {
        int dot = path.lastIndexOf('.');
        return dot<0 ? null : LANGUAGES.get(path.substring(dot+1).toLowerCase(Locale.ROOT));
    }

    static boolean excluded(String path) {
        return Arrays.stream(path.split("/")).anyMatch(EXCLUDED::contains) ||
            path.endsWith(".min.js") || path.endsWith(".min.css") || path.endsWith(".d.ts");
    }

}
