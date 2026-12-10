package com.das.analysis;

import java.util.*;
import java.time.Instant;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.type.TypeReference;

@Component
class GithubAnalysis {
    private static final Pattern COAUTHOR = Pattern.compile("(?im)^Co-authored-by:\\s*([^<\\r\\n]+)\\s*<([^>\\r\\n]+)>\\s*$");
    private static final Pattern NOREPLY = Pattern.compile("(?i)^(?:\\d+\\+)?([a-z0-9-]+)@users\\.noreply\\.github\\.com$");
    private static final Pattern ISSUE_REFERENCE = Pattern.compile("(?i)(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?)\\s+#(\\d+)");
    private final GithubClient github;
    private final JdbcClient db;
    private final ObjectMapper json;
    private static final TypeReference<List<Map<String,Object>>> ROWS = new TypeReference<>() {};

    GithubAnalysis(GithubClient github, JdbcClient db, ObjectMapper json) {
        this.github = github;
        this.db = db;
        this.json = json;
    }

    Map<String,Object> sync(GithubClient.Repo repo,SyncPeriod period,JsonNode previous) {
        var started=Instant.now();
        var repository = github.get(repo,"",Map.of());
        boolean bounded=period.from()!=null || period.to()!=null;
        var head=bounded?"":commitHead(repo);
        var prior=bounded?null:eligible(previous,repo);
        var issueFilters=prior==null?Map.of("state","all"):Map.of("state","all","sort","updated","direction","desc",
            "since",Instant.parse(prior.path("issueWatermark").asString()).minusSeconds(60).toString());
        var issues = github.pages(repo,"/issues",issueFilters,5);
        if (prior!=null && issues.truncated()) {
            prior=null;
            issues=github.pages(repo,"/issues",Map.of("state","all"),5);
        }
        var commitDelta=prior==null?Optional.<GithubClient.Page>empty():compareCommits(repo,prior.path("commitHead").asString(),head);
        var commits = commitDelta.orElseGet(()->github.pages(repo,"/commits",period.commits(head.isBlank()?repo.ref():head),5));
        boolean partialCommits=commits.truncated() || commitDelta.isPresent() && prior.path("partialDetails").path("commits").asBoolean();
        var pulls = github.pages(repo,"/pulls",Map.of("state","all","sort","updated","direction","desc"),3);
        var branches = github.pages(repo,"/branches",Map.of(),2);
        var students = db.sql("""
            select s.id,s.github_login,s.github_user_id,s.commit_email from students s join team_members m on m.student_id=s.id
            where m.team_id=?
            """).param(repo.teamId()).query().listOfRows();
        var accounts = new HashMap<String,Long>();
        for (var student : students) {
            Long id=(Long)student.get("id");
            for (String field:List.of("github_login","github_user_id","commit_email")) {
                Object account=student.get(field);
                if (account!=null) accounts.put(field+":"+account.toString().toLowerCase(Locale.ROOT),id);
            }
        }
        var issueRows=issues.rows().stream().filter(row->!row.hasNonNull("pull_request"))
            .filter(row->period.includes(text(row,"created_at"))||period.includes(text(row,"updated_at"))).toList();
        List<Map<String,Object>> updatedIssues=issueRows.stream().map(this::issue).toList();
        var issueComments=new ArrayList<Map<String,Object>>();
        boolean partialComments=prior!=null && prior.path("partialDetails").path("issueComments").asBoolean();
        var completeCommentIssues=new HashSet<Integer>();
        int commentRequests=0;
        for (var row:issueRows) {
            int number=row.path("number").asInt();
            if (row.path("comments").asInt()==0) { completeCommentIssues.add(number); continue; }
            if (commentRequests++>=6) { partialComments=true; break; }
            try {
                var comments=github.pages(repo,"/issues/"+number+"/comments",Map.of(),1);
                partialComments|=comments.truncated();
                if (!comments.truncated()) completeCommentIssues.add(number);
                for (var comment:comments.rows()) {
                    if (period.includes(text(comment,"created_at"))) issueComments.add(Map.of("issue",number,
                        "author",text(comment.path("user"),"login"),"createdAt",text(comment,"created_at"),
                        "url",text(comment,"html_url"),"summary",truncate(text(comment,"body"),1000)));
                }
            } catch (IllegalStateException unavailable) {
                partialComments=true;
                break;
            }
        }
        if (prior!=null) {
            var earlierComments=rows(prior,"issueComments").stream()
                .filter(comment->!completeCommentIssues.contains(comment.get("issue"))).toList();
            issueComments=new ArrayList<>(combine(earlierComments,issueComments,"url"));
        }
        var resultIssues=combine(rows(prior,"issues"),updatedIssues,"number");
        var newCommits=new ArrayList<>(commits.rows().stream().map(row->commit(row,accounts)).toList());
        if (commitDelta.isPresent()) Collections.reverse(newCommits);
        var resultCommits=combine(rows(commitDelta.isPresent()?prior:null,"commits"),newCommits,"sha");
        var authorTotals=new TreeMap<Long,int[]>();
        int commitRequests=0;
        for (var commit:resultCommits) {
            if (!(commit.get("studentId") instanceof Number student) || !"STUDENT".equals(commit.get("kind"))) continue;
            var totals=authorTotals.computeIfAbsent(student.longValue(),ignored->new int[5]);
            totals[0]++;
            if (commit.get("change") instanceof Map<?,?> known) {
                totals[1]++;
                totals[2]+=((Number)known.get("added")).intValue();
                totals[3]+=((Number)known.get("deleted")).intValue();
                totals[4]+=((Number)known.get("files")).intValue();
                continue;
            }
            if (commitRequests++>=12) continue;
            String sha=Objects.toString(commit.get("sha"),"");
            if (!sha.matches("[a-f0-9]{40,64}")) continue;
            try {
                var detail=github.get(repo,"/commits/"+sha,Map.of("per_page",100));
                int added=0,deleted=0,files=0;
                for (var change:detail.path("files")) {
                    if (SourceAnalysis.excluded(text(change,"filename"))) continue;
                    added+=change.path("additions").asInt();
                    deleted+=change.path("deletions").asInt();
                    files++;
                }
                totals[1]++;
                totals[2]+=added; totals[3]+=deleted; totals[4]+=files;
                commit.put("change",Map.of("added",added,"deleted",deleted,"files",files,"possiblyPartial",detail.path("files").size()>=100));
            } catch(IllegalStateException unavailable) {
                commitRequests=12;
            }
        }
        List<Map<String,Object>> resultPulls = new ArrayList<>();
        List<Map<String,Object>> resultReviews = new ArrayList<>();
        boolean partialReviews = false;
        int index = 0;
        var prioritized=pulls.rows().stream().sorted(Comparator.comparing(row->!row.hasNonNull("merged_at"))).toList();
        for (var row : prioritized) {
            if (!(period.includes(text(row,"created_at")) || period.includes(text(row,"updated_at")))) continue;
            int number = row.path("number").asInt();
            var result = summary(row);
            result.put("baseRef",text(row.path("base"),"ref"));
            result.put("headRef",text(row.path("head"),"ref"));
            result.put("updatedAt",text(row,"updated_at"));
            result.put("state",text(row,"state"));
            result.put("author",text(row.path("user"),"login"));
            result.put("linkedIssueReferences",ISSUE_REFERENCE
                .matcher(text(row,"body")).results().map(match -> match.group(1)).distinct().toList());
            resultPulls.add(result);
            if (index++ >= 16) {
                partialReviews = true;
                continue;
            }
            try {
                var reviews=reviews(repo,number,period);
                partialReviews|=reviews.partial();
                resultReviews.addAll(reviews.reviews());
            } catch (IllegalStateException unavailable) {
                partialReviews = true;
                index = 16;
            }
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("repository",text(repository,"full_name"));
        result.put("issues",resultIssues);
        result.put("commits",resultCommits);
        result.put("pullRequests",resultPulls);
        result.put("reviews",resultReviews);
        result.put("issueComments",issueComments);
        result.put("branches",branches.rows().stream().map(row->Map.of("name",text(row,"name"),
            "sha",text(row.path("commit"),"sha"),"protected",row.path("protected").asBoolean())).toList());
        result.put("workflows",workflows(repo,period));
        result.put("partial",issues.truncated()||partialCommits||pulls.truncated()||branches.truncated()||partialReviews||partialComments);
        result.put("partialDetails",Map.of("issues",issues.truncated(),"commits",partialCommits,"pullRequests",pulls.truncated(),
            "branches",branches.truncated(),"reviews",partialReviews,"issueComments",partialComments));
        String projects=attachProjects(issueRows,updatedIssues);
        if (prior!=null && projects.equals("対象なし")) projects=prior.path("projectsFieldStatus").asString(projects);
        result.put("projectsFieldStatus",projects);
        var classifications=new HashMap<Integer,String>();
        db.sql("select issue_number,category from issue_classifications where repository_id=?").param(repo.id()).query().listOfRows()
            .forEach(row->classifications.put((Integer)row.get("issue_number"),(String)row.get("category")));
        for (var issue:resultIssues) {
            int number=(int)issue.get("number");
            if (classifications.containsKey(number)) issue.put("classification",classifications.get(number));
        }
        var today=period.to()==null?java.time.LocalDate.now(java.time.ZoneId.of("Asia/Tokyo")):period.to();
        result.put("issueMetrics",IssueMetrics.summarize(resultIssues,today));
        result.put("metricsAsOf",today.toString());
        result.put("studentChanges",authorTotals.entrySet().stream().map(entry->{
            int[] values=entry.getValue();
            return Map.of("studentId",entry.getKey(),"commits",values[0],"sampledCommits",values[1],
                "added",values[2],"deleted",values[3],"files",values[4]);
        }).toList());
        result.put("commitRef",repo.ref());
        result.put("commitHead",head);
        result.put("issueWatermark",started.truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
        result.put("syncMode",bounded?"PERIOD":prior==null?"FULL":"INCREMENTAL");
        result.put("commitSyncMode",commitDelta.isPresent()?"INCREMENTAL":"FULL");
        result.put("period",period.parameters());
        return result;
    }

    record Workflow(long id,String name,String status,String conclusion,String sha,String ref,String event,String createdAt,String url) {}
    record WorkflowRuns(String status,List<Workflow> rows) {}

    WorkflowRuns workflows(GithubClient.Repo repo,SyncPeriod period) {
        var runs=new LinkedHashMap<Long,Workflow>();
        try {
            for (int page=1;page<=3;page++) {
                var args=new HashMap<String,Object>(period.workflows());
                args.put("per_page",30);
                args.put("page",page);
                var response=github.get(repo,"/actions/runs",args);
                var batch=response.path("workflow_runs");
                int total=response.path("total_count").asInt(-1);
                if (!batch.isArray() || total<0) return new WorkflowRuns("UNAVAILABLE",List.copyOf(runs.values()));
                for (var run:batch) {
                    long id=run.path("id").asLong();
                    String created=text(run,"created_at");
                    if (id<=0 || !period.includes(created)) continue;
                    runs.put(id,new Workflow(id,text(run,"name"),text(run,"status"),text(run,"conclusion"),text(run,"head_sha"),
                        text(run,"head_branch"),text(run,"event"),created,text(run,"html_url")));
                }
                if (batch.size()<30 || page*30>=total) return new WorkflowRuns("COMPLETE",List.copyOf(runs.values()));
            }
            return new WorkflowRuns("PARTIAL",List.copyOf(runs.values()));
        } catch (IllegalStateException unavailable) {
            return new WorkflowRuns(unavailable instanceof GithubClient.RateLimited?"RATE_LIMITED":"UNAVAILABLE",List.copyOf(runs.values()));
        }
    }

    private JsonNode eligible(JsonNode previous,GithubClient.Repo repo) {
        if (previous==null || !repo.ref().equals(previous.path("commitRef").asString()) ||
            !previous.path("partialDetails").path("issues").isBoolean() || previous.path("partialDetails").path("issues").asBoolean() ||
            !previous.path("issueWatermark").isTextual() || !previous.path("period").isEmpty()) return null;
        return previous;
    }

    private String commitHead(GithubClient.Repo repo) {
        var first=github.get(repo,"/commits",Map.of("sha",repo.ref(),"per_page",1));
        String sha=text(first.path(0),"sha");
        if (!sha.matches("[a-f0-9]{40,64}")) throw new IllegalStateException("GitHubの対象コミットを確認できません。");
        return sha;
    }

    private Optional<GithubClient.Page> compareCommits(GithubClient.Repo repo,String base,String head) {
        if (!base.matches("[a-f0-9]{40,64}")) return Optional.empty();
        if (base.equals(head)) return Optional.of(new GithubClient.Page(List.of(),false));
        try {
            var diff=github.get(repo,"/compare/"+base+"..."+head,Map.of("per_page",100));
            var commits=diff.path("commits");
            int count=diff.path("total_commits").asInt(-1);
            if (!"ahead".equals(text(diff,"status")) || diff.path("behind_by").asInt(-1)!=0 ||
                !commits.isArray() || count<=0 || count!=commits.size()) return Optional.empty();
            return Optional.of(new GithubClient.Page(commits.valueStream().toList(),false));
        } catch (GithubClient.RateLimited limited) {
            throw limited;
        } catch (IllegalStateException unavailable) {
            return Optional.empty();
        }
    }

    private List<Map<String,Object>> rows(JsonNode snapshot,String key) {
        return snapshot==null?List.of():json.convertValue(snapshot.path(key),ROWS);
    }

    private List<Map<String,Object>> combine(List<Map<String,Object>> earlier,List<Map<String,Object>> current,String key) {
        var byKey=new LinkedHashMap<Object,Map<String,Object>>();
        for (var row:current) byKey.put(row.get(key),row);
        for (var row:earlier) byKey.putIfAbsent(row.get(key),row);
        return new ArrayList<>(byKey.values());
    }

    record Reviews(int pullRequest,List<Map<String,Object>> reviews,boolean partial) {}

    Reviews reviews(GithubClient.Repo repo,int number,SyncPeriod period) {
        var page=github.pages(repo,"/pulls/"+number+"/reviews",Map.of(),3);
        var reviews=new ArrayList<Map<String,Object>>();
        for(var review:page.rows()) {
            String submitted=text(review,"submitted_at");
            if (!period.includes(submitted)) continue;
            reviews.add(Map.of("pullRequest",number,"author",text(review.path("user"),"login"),"state",text(review,"state"),
                "url",text(review,"html_url"),"submittedAt",submitted,"summary",truncate(text(review,"body"),1000)));
        }
        return new Reviews(number,reviews,page.truncated());
    }

    private String attachProjects(List<JsonNode> issues,List<Map<String,Object>> summaries) {
        var ids=issues.stream().map(row->text(row,"node_id")).filter(id->!id.isBlank()).limit(40).toList();
        if (ids.isEmpty()) return "対象なし";
        try {
            var fetched=github.issueProjectFields(ids);
            if (fetched.isEmpty()) return "認証なし";
            var byNumber=new HashMap<Integer,Map<String,Object>>();
            for (var summary:summaries) byNumber.put((Integer)summary.get("number"),summary);
            boolean partial=ids.size()<issues.size();
            for (var row:fetched.get()) {
                var summary=byNumber.get(row.path("number").asInt());
                if (summary==null) { partial=true; continue; }
                var projects=row.path("projectItems");
                partial|=projects.path("pageInfo").path("hasNextPage").asBoolean();
                var fields=new ArrayList<Map<String,String>>();
                for (var project:projects.path("nodes")) {
                    var fieldValues=project.path("fieldValues");
                    partial|=fieldValues.path("pageInfo").path("hasNextPage").asBoolean();
                    for (var field:fieldValues.path("nodes")) {
                        String label=text(field.path("field"),"name");
                        String value=field.path("date").asString(field.path("name").asString(field.path("text").asString("")));
                        if (!label.isBlank() && !value.isBlank()) fields.add(Map.of("field",label,"value",value,
                            "project",text(project.path("project"),"title"),"url",text(project.path("project"),"url")));
                    }
                }
                summary.put("projectFields",fields);
                Object checks=summary.get("issueBodyChecks");
                if (checks instanceof Map<?,?> map) {
                    var combined=new LinkedHashMap<String,Boolean>();
                    map.forEach((key,value)->combined.put((String)key,(Boolean)value));
                    for (var field:fields) {
                        String label=field.get("field").toLowerCase(Locale.ROOT);
                        if (label.matches("status|ステータス|進捗")) combined.put("Status",true);
                        if (label.matches("due date|期限|期日|target date")) combined.put("Due Date",true);
                    }
                    summary.put("managementChecks",combined);
                    if (Objects.toString(summary.get("dueDate"),"").isBlank()) fields.stream()
                        .filter(field->field.get("field").toLowerCase(Locale.ROOT).matches("due date|期限|期日|target date"))
                        .map(field->IssueMetrics.date(field.get("value"))).filter(date->!date.isBlank()).findFirst()
                        .ifPresent(date->summary.put("dueDate",date));
                }
            }
            return partial?"一部取得":"取得済み";
        } catch(IllegalStateException unavailable) {
            return "権限不足または取得不可";
        }
    }

    private String truncate(String value,int length) {
        return value.length()<=length?value:value.substring(0,length);
    }

    private Map<String,Object> issue(JsonNode row) {
        var result = summary(row);
        String body = text(row,"body");
        var present = new LinkedHashMap<String,Boolean>();
        present.put("Title",!text(row,"title").isBlank());
        present.put("Description",!body.isBlank());
        present.put("Assignees",!row.path("assignees").isEmpty());
        present.put("Labels",!row.path("labels").isEmpty());
        present.put("Due Date",matchesHeading(body,"due date|期限|期日"));
        present.put("Acceptance Criteria",matchesHeading(body,"acceptance criteria|完了条件|受入条件"));
        present.put("Status",matchesHeading(body,"status|ステータス|進捗"));
        present.put("Comments",row.path("comments").asInt()>0);
        present.put("Result",matchesHeading(body,"result|結果|完了報告"));
        present.put("Pull Request",matchesHeading(body,"pull request|関連PR|関連 PR"));
        result.put("issueBodyChecks",present);
        result.put("state",text(row,"state"));
        result.put("createdAt",text(row,"created_at"));
        result.put("closedAt",text(row,"closed_at"));
        result.put("labels",row.path("labels").valueStream().map(label -> text(label,"name")).toList());
        result.put("updatedAt",text(row,"updated_at"));
        result.put("milestone",text(row.path("milestone"),"title"));
        String dueAt=text(row.path("milestone"),"due_on");
        result.put("milestoneDueAt",dueAt);
        String dueDate=IssueMetrics.dueFromBody(body);
        if (dueDate.isBlank()) dueDate=IssueMetrics.date(dueAt);
        result.put("dueDate",dueDate);
        if (!dueDate.isBlank()) present.put("Due Date",true);
        result.put("classification",IssueMetrics.candidate(String.join(" ",row.path("labels").valueStream().map(label->text(label,"name")).toList())
            +" "+text(row,"title")));
        result.put("commentCount",row.path("comments").asInt());
        result.put("assignees",row.path("assignees").valueStream().map(person -> text(person,"login")).toList());
        return result;
    }

    private boolean matchesHeading(String body, String alternatives) {
        return Pattern.compile("(?im)^\\s*(?:[#*_-]+\\s*)?(?:" + alternatives + ")(?:[：:\\s*]|$)").matcher(body).find();
    }

    private Map<String,Object> commit(JsonNode row, Map<String,Long> accounts) {
        String actor = text(row.path("author"),"login");
        String message = text(row.path("commit"),"message");
        Set<String> coauthors = new LinkedHashSet<>();
        Set<Long> linkedCoauthors=new LinkedHashSet<>();
        COAUTHOR.matcher(message).results().forEach(match -> {
            var login = NOREPLY.matcher(match.group(2));
            String email=match.group(2).strip().toLowerCase(Locale.ROOT);
            Long found=accounts.get("commit_email:"+email);
            if (login.matches()) {
                String username=login.group(1).toLowerCase(Locale.ROOT);
                coauthors.add(username);
                if (found==null) found=accounts.get("github_login:"+username);
            }
            if (found!=null) linkedCoauthors.add(found);
        });
        var result = new LinkedHashMap<String,Object>();
        result.put("sha",text(row,"sha"));
        result.put("url",text(row,"html_url"));
        result.put("title",message.lines().findFirst().orElse(""));
        result.put("author",actor);
        String githubId=text(row.path("author"),"id");
        String email=text(row.path("commit").path("author"),"email").strip().toLowerCase(Locale.ROOT);
        Long student=accounts.get("github_user_id:"+githubId);
        if (student==null) student=accounts.get("github_login:"+actor.toLowerCase(Locale.ROOT));
        if (student==null) student=accounts.get("commit_email:"+email);
        result.put("studentId",student);
        result.put("kind","Bot".equalsIgnoreCase(text(row.path("author"),"type")) || actor.endsWith("[bot]")?"BOT":
            row.path("parents").size()>1?"MERGE":student!=null?"STUDENT":"UNASSIGNED");
        result.put("coauthors",coauthors);
        result.put("coauthorStudentIds",linkedCoauthors);
        result.put("date",text(row.path("commit").path("author"),"date"));
        return result;
    }

    private Map<String,Object> summary(JsonNode row) {
        var result = new LinkedHashMap<String,Object>();
        result.put("number",row.path("number").asInt());
        result.put("title",text(row,"title"));
        result.put("url",text(row,"html_url"));
        return result;
    }

    static String text(JsonNode value, String field) {
        return value.path(field).asString("");
    }
}
