package com.das.analysis;

import java.util.*;
import java.util.regex.Pattern;
import com.github.javaparser.*;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.stmt.*;
import com.github.javaparser.ast.expr.ConditionalExpr;

final class CodeMetrics {
    private static final Map<String,Pattern> REFERENCES=Map.ofEntries(
        signal("Spring Boot","(?m)^\\s*import org\\.springframework\\.boot\\."),
        signal("Spring MVC","(?m)^\\s*import org\\.springframework\\.web\\."),
        signal("Spring Security","(?m)^\\s*import org\\.springframework\\.security\\."),
        signal("Spring Data JPA","(?m)^\\s*import org\\.springframework\\.data\\.jpa\\."),
        signal("Hibernate","(?m)^\\s*import org\\.hibernate\\."),
        signal("JDBC","(?m)^\\s*import (?:java\\.sql|org\\.springframework\\.jdbc)\\."),
        signal("JUnit","(?m)^\\s*import org\\.junit\\."),
        signal("Mockito","(?m)^\\s*import (?:static )?org\\.mockito\\."),
        signal("React","(?m)^\\s*import.+(?:from\\s*)?['\"]react(?:/[^'\"]*)?['\"]"),
        signal("Next.js","(?m)^\\s*import.+['\"]next(?:/[^'\"]*)?['\"]"),
        signal("Vue.js","(?m)^\\s*import.+['\"]vue(?:/[^'\"]*)?['\"]"),
        signal("PostgreSQL","jdbc:postgresql:|(?m)^\\s*image:\\s*['\"]?postgres[:@]"),
        signal("Playwright","(?m)^\\s*import (?:com\\.microsoft\\.playwright\\.|.+['\"]@playwright/test['\"])"),
        signal("Tailwind CSS","@import\\s+['\"]tailwindcss['\"]|@tailwind\\s+(?:base|components|utilities)"));
    private static final Pattern IMPLEMENTATION=Pattern.compile(
        "(?m)^[ \\t]*(?:@[ \\t]*)?(SpringBootApplication|RestController|Controller|Entity|Repository|Bean|Test|ParameterizedTest)\\b");
    private static final Pattern SQL_DDL=Pattern.compile("(?im)^\\s*(?:create|alter)\\s+(?:table|index|schema|view)\\b");

    record Observation(String rule,int line,String message) {}
    record JavaInfo(int methods,int types,int parseErrors,Set<String> layers,List<Observation> observations) {
        JavaInfo(int methods,int types,int parseErrors) { this(methods,types,parseErrors,Set.of(),List.of()); }
    }

    private CodeMetrics() {}

    static JavaInfo javaInfo(String content) {
        if (content.isBlank()) return new JavaInfo(0,0,0);
        var parser=new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
        var result=parser.parse(content);
        return result.getResult().filter(value->result.isSuccessful())
            .map(unit->{
                var types=unit.findAll(TypeDeclaration.class);
                var methods=unit.findAll(MethodDeclaration.class);
                var layers=new TreeSet<String>();
                for (var node:types) {
                    TypeDeclaration<?> type=node;
                    type.getAnnotations().forEach(annotation -> {
                        String name=annotation.getName().getIdentifier();
                        if (Set.of("Controller","RestController","Service","Repository","Entity","Configuration",
                            "ControllerAdvice","RestControllerAdvice","EnableWebSecurity").contains(name)) layers.add(name);
                    });
                    if (type.getNameAsString().endsWith("Dto")) layers.add("DTO");
                }
                var observations=new ArrayList<Observation>();
                for (var method:methods) {
                    int branches=1+method.findAll(IfStmt.class).size()+method.findAll(ForStmt.class).size()
                        +method.findAll(ForEachStmt.class).size()+method.findAll(WhileStmt.class).size()
                        +method.findAll(SwitchEntry.class).size()+method.findAll(ConditionalExpr.class).size()
                        +method.findAll(CatchClause.class).size();
                    int first=method.getBegin().map(position->position.line).orElse(1);
                    int size=method.getEnd().map(position->position.line-first+1).orElse(0);
                    if (branches>10) observations.add(new Observation("BRANCH_COUNT",first,
                        method.getNameAsString()+" の推定分岐数は "+branches+"。責務の分割とテスト範囲を確認してください。"));
                    if (size>60) observations.add(new Observation("LONG_METHOD",first,
                        method.getNameAsString()+" は "+size+" 行。処理のまとまりと責務を確認してください。"));
                }
                for (var handler:unit.findAll(CatchClause.class)) {
                    if (handler.getBody().getStatements().isEmpty()) observations.add(new Observation("EMPTY_CATCH",
                        handler.getBegin().map(position->position.line).orElse(1),"空のcatchです。意図と例外処理を確認してください。"));
                }
                return new JavaInfo(methods.size(),types.size(),0,layers,observations);
            })
            .orElse(new JavaInfo(0,0,1));
    }

    static Map<String,String> technologies(String path,String content) {
        var signals=new HashMap<String,String>();
        REFERENCES.forEach((name,pattern)->{
            if (pattern.matcher(content).find()) signals.put(name,"REFERENCED");
        });
        IMPLEMENTATION.matcher(content).results().forEach(match->{
            if (!match.group().contains("@")) return;
            String technology=switch(match.group(1)) {
                case "SpringBootApplication" -> "Spring Boot";
                case "RestController","Controller" -> "Spring MVC";
                case "Entity" -> content.contains("jakarta.persistence") || content.contains("javax.persistence")?"JPA":null;
                case "Repository" -> signals.containsKey("Spring Data JPA")?"Spring Data JPA":null;
                case "Bean" -> signals.containsKey("Spring Security")?"Spring Security":null;
                case "Test","ParameterizedTest" -> signals.containsKey("JUnit")?"JUnit":null;
                default -> null;
            };
            if (technology!=null) signals.put(technology,"IMPLEMENTED");
        });
        if (path.endsWith(".sql") && SQL_DDL.matcher(content).find()) signals.put("SQL","IMPLEMENTED");
        if (path.endsWith("Dockerfile") || path.endsWith("compose.yaml") || path.endsWith("docker-compose.yml")) {
            signals.put("Docker","REFERENCED");
        }
        if (path.startsWith(".github/workflows/")) signals.put("GitHub Actions","REFERENCED");
        return signals;
    }

    static Map<String,Long> databaseInfo(String sql) {
        var results=new LinkedHashMap<String,Long>();
        Map<String,String> patterns=Map.of("tableDefinitions","create\\s+table","primaryKeys","primary\\s+key",
            "foreignKeys","foreign\\s+key|references","uniqueConstraints","unique","notNullConstraints","not\\s+null");
        for (var entry:patterns.entrySet()) results.put(entry.getKey(),Pattern.compile("(?i)\\b(?:"+entry.getValue()+")\\b")
            .matcher(sql).results().count());
        return results;
    }

    private static Map.Entry<String,Pattern> signal(String name,String pattern) {
        return Map.entry(name,Pattern.compile(pattern));
    }

    static int lines(String content,String language) {
        String start="HTML".equals(language)||"Vue".equals(language)?"<!--":"/*";
        String end=start.equals("<!--")?"-->":"*/";
        String lineMarker=switch(language) {
            case "Python","Ruby","設定" -> "#";
            case "SQL" -> "--";
            case "HTML","Vue" -> "";
            default -> "//";
        };
        boolean block=false;
        int count=0;
        for (String line:content.lines().toList()) {
            boolean code=false;
            char quote=0;
            for (int position=0;position<line.length();) {
                if (block) {
                    int close=line.indexOf(end,position);
                    if (close<0) break;
                    position=close+end.length();
                    block=false;
                    continue;
                }
                char ch=line.charAt(position);
                if (quote!=0) {
                    if (ch==quote) quote=0;
                    position+=ch=='\\'?2:1;
                } else if (line.startsWith(start,position)) {
                    block=true;
                    position+=start.length();
                } else if (!lineMarker.isEmpty() && line.startsWith(lineMarker,position)) {
                    break;
                } else {
                    if (!Character.isWhitespace(ch)) code=true;
                    if (ch=='\''||ch=='"'||ch=='`') quote=ch;
                    position++;
                }
            }
            if (code) count++;
        }
        return count;
    }
}
