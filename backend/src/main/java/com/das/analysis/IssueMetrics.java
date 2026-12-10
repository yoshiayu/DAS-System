package com.das.analysis;

import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

final class IssueMetrics {
    static final Set<String> CATEGORIES=Set.of("MANAGEMENT","REQUIREMENTS","BASIC_DESIGN","DETAILED_DESIGN","FEATURE",
        "DATABASE","TEST","BUG","TECHNICAL","QUALITY","DOCUMENTATION","PRESENTATION","UNCLASSIFIED");
    private static final ZoneId ZONE=ZoneId.of("Asia/Tokyo");
    private static final Pattern DUE=Pattern.compile("(?im)^\\s*(?:[#*>-]+[ \\t]*)?(?:due[ \\t]*date|期限|期日)[:：* \\t]*(?:\\R[ \\t]*)?(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})");
    private static final Map<String,Pattern> CLASSIFIERS=new LinkedHashMap<>();
    static {
        for (String[] item : new String[][]{
            {"BUG","bug|不具合|障害|バグ"},{"REQUIREMENTS","requirements?|要件定義"},
            {"DETAILED_DESIGN","詳細設計|detail(?:ed)? design"},{"BASIC_DESIGN","基本設計|basic design"},
            {"DATABASE","database|データベース|migration"},{"QUALITY","refactor|品質改善"},
            {"TEST","test|試験|テスト"},{"DOCUMENTATION","documentation|readme|文書"},
            {"PRESENTATION","presentation|発表|スライド"},{"MANAGEMENT","management|進捗管理|計画"},
            {"TECHNICAL","tech(?:nical)? debt|技術課題|調査"},{"FEATURE","feature|機能開発|機能追加"}
        }) CLASSIFIERS.put(item[0],Pattern.compile(item[1],Pattern.CASE_INSENSITIVE));
    }
    private IssueMetrics() {}

    static String candidate(String summary) {
        return CLASSIFIERS.entrySet().stream().filter(entry->entry.getValue().matcher(summary).find())
            .map(Map.Entry::getKey).findFirst().orElse("UNCLASSIFIED");
    }

    static String dueFromBody(String body) {
        var match=DUE.matcher(body);
        if (!match.find()) return "";
        try { return LocalDate.of(Integer.parseInt(match.group(1)),Integer.parseInt(match.group(2)),
            Integer.parseInt(match.group(3))).toString(); }
        catch(DateTimeException invalid) { return ""; }
    }

    static String date(String value) {
        if (value==null || value.isBlank()) return "";
        try { return value.length()==10?LocalDate.parse(value).toString():Instant.parse(value).atZone(ZONE).toLocalDate().toString(); }
        catch (DateTimeException invalid) { return ""; }
    }

    static Map<String,Object> summarize(List<Map<String,Object>> issues,LocalDate today) {
        int closed=0,assigned=0,due=0,eligible=0,onTime=0,criteria=0,checks=0,reporting=0,overdue=0,stale=0;
        int bugs=0,fixedBugs=0,linked=0,lastWeek=0;
        for (var issue:issues) {
            Map<?,?> fields=(Map<?,?>)issue.getOrDefault("managementChecks",issue.get("issueBodyChecks"));
            checks+=(int)fields.values().stream().filter(Boolean.TRUE::equals).count();
            if (Boolean.TRUE.equals(fields.get("Assignees"))) assigned++;
            if (Boolean.TRUE.equals(fields.get("Acceptance Criteria"))) criteria++;
            if (Boolean.TRUE.equals(fields.get("Comments"))) reporting++;
            if (Boolean.TRUE.equals(fields.get("Pull Request"))) linked++;
            boolean done=issue.get("state").equals("closed");
            if (done) closed++;
            boolean bug="BUG".equals(issue.get("classification"));
            if (bug) { bugs++; if (done) fixedBugs++; }
            String dueDate=(String)issue.get("dueDate");
            if (dueDate!=null && !dueDate.isEmpty()) {
                due++;
                if (done) {
                    String closedDate=date((String)issue.get("closedAt"));
                    if (!closedDate.isBlank()) {
                        eligible++;
                        if (closedDate.compareTo(dueDate)<=0) onTime++;
                    }
                } else if (dueDate.compareTo(today.toString())<0) overdue++;
            }
            String updated=date((String)issue.get("updatedAt"));
            if (!done && !updated.isBlank() && LocalDate.parse(updated).isBefore(today.minusDays(14))) stale++;
            String created=date((String)issue.get("createdAt"));
            if (!created.isBlank() && !LocalDate.parse(created).isBefore(today.minusDays(6)) && !LocalDate.parse(created).isAfter(today)) lastWeek++;
        }
        return Map.ofEntries(Map.entry("total",issues.size()),Map.entry("closed",closed),Map.entry("open",issues.size()-closed),
            Map.entry("completeness",ratio(checks,issues.size()*10)),Map.entry("assigned",ratio(assigned,issues.size())),
            Map.entry("withDueDate",ratio(due,issues.size())),Map.entry("onTime",ratio(onTime,eligible)),
            Map.entry("withCriteria",ratio(criteria,issues.size())),Map.entry("withReports",ratio(reporting,issues.size())),
            Map.entry("linkedPullRequests",ratio(linked,issues.size())),Map.entry("closedBugs",ratio(fixedBugs,bugs)),
            Map.entry("overdue",overdue),Map.entry("stale",stale),Map.entry("createdInLastWeek",ratio(lastWeek,issues.size())));
    }

    private static Map<String,Integer> ratio(int numerator,int denominator) {
        return Map.of("numerator",numerator,"denominator",denominator);
    }
}
