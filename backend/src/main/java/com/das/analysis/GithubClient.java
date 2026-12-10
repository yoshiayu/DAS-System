package com.das.analysis;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
class GithubClient {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json;
    private final String token;
    private final Map<URI,JsonNode> immutableBlobs=Collections.synchronizedMap(new LinkedHashMap<>(256,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<URI,JsonNode> oldest) { return size()>256; }
    });

    static final class RateLimited extends IllegalStateException {
        private final Instant retryAt;
        RateLimited(Instant retryAt) {
            super("GitHub APIの取得上限。再試行予定 "+retryAt.atZone(java.time.ZoneId.of("Asia/Tokyo")).toLocalDateTime()+" JST");
            this.retryAt=retryAt;
        }
        Instant retryAt() { return retryAt; }
    }

    GithubClient(ObjectMapper json, @Value("${das.github-token}") String token) {
        this.json = json;
        this.token = token;
    }

    record Repo(long id, long teamId, String owner, String name, String ref, String baseline) {
        String route(String suffix) { return "/repos/" + owner + "/" + name + suffix; }
    }

    JsonNode get(Repo repo, String suffix, Map<String,?> parameters) {
        var url = org.springframework.web.util.UriComponentsBuilder.fromUriString("https://api.github.com")
            .path(repo.route(suffix));
        var variables = new HashMap<String,Object>();
        parameters.forEach((key,value) -> {
            url.queryParam(key, "{" + key + "}");
            variables.put(key,value);
        });
        URI uri = url.encode().buildAndExpand(variables).toUri();
        boolean immutable=suffix.matches("/git/blobs/[a-f0-9]{40,64}");
        JsonNode cached=immutable?immutableBlobs.get(uri):null;
        if (cached!=null) return cached;
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
            .header("Accept","application/vnd.github+json").header("User-Agent","DAS-Assessment")
            .header("X-GitHub-Api-Version","2022-11-28");
        if (!token.isBlank()) request.header("Authorization","Bearer " + token);
        try {
            for (int attempt = 0; attempt < 3; attempt++) {
                var response = http.send(request.GET().build(),HttpResponse.BodyHandlers.ofInputStream());
                try (var body = response.body()) {
                    if (response.statusCode() >= 500 && attempt < 2) {
                        Thread.sleep(300L * (attempt+1));
                        continue;
                    }
                    var headers=response.headers();
                    if (response.statusCode()==429 ||
                        response.statusCode()==403 && ("0".equals(headers.firstValue("X-RateLimit-Remaining").orElse("")) ||
                        headers.firstValue("Retry-After").isPresent())) {
                        Instant now=Instant.now();
                        Instant retry=now.plusSeconds(headers.firstValueAsLong("Retry-After").orElse(60));
                        if ("0".equals(headers.firstValue("X-RateLimit-Remaining").orElse(""))) {
                            Instant reset=Instant.ofEpochSecond(headers.firstValueAsLong("X-RateLimit-Reset").orElse(now.getEpochSecond()+60));
                            if (reset.isAfter(retry)) retry=reset;
                        }
                        if (retry.isAfter(now.plusSeconds(7200))) retry=now.plusSeconds(7200);
                        throw new RateLimited(retry.plusSeconds(2));
                    }
                    if (response.statusCode() != 200) {
                        String hint = switch (response.statusCode()) {
                            case 401, 404 -> "認証またはリポジトリ・refを確認してください。";
                            case 403, 429 -> "権限またはAPIレート上限を確認してください。";
                            default -> "時間を置いて再試行してください。";
                        };
                        throw new IllegalStateException("GitHub HTTP " + response.statusCode() + "。"+hint);
                    }
                    byte[] bytes = body.readNBytes(8*1024*1024 + 1);
                    if (bytes.length>8*1024*1024) throw new IllegalStateException("GitHubレスポンス容量上限を超過しました。");
                    JsonNode result=json.readTree(bytes);
                    if (immutable && bytes.length<=400_000) immutableBlobs.put(uri,result);
                    return result;
                }
            }
            throw new IllegalStateException("GitHubの再試行上限に達しました。");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("GitHub取得を中断しました。");
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("GitHubに接続できませんでした。");
        }
    }

    Optional<JsonNode> issueProjectFields(List<String> ids) {
        if (token.isBlank()) return Optional.empty();
        String query="""
            query IssueProjectFields($ids: [ID!]!) {
                nodes(ids: $ids) {
                    ... on Issue {
                        number
                        projectItems(first: 5, includeArchived: false) {
                            pageInfo { hasNextPage }
                            nodes {
                                project { title url }
                                fieldValues(first: 25) {
                                    pageInfo { hasNextPage }
                                    nodes {
                                        ... on ProjectV2ItemFieldDateValue { date field { ... on ProjectV2FieldCommon { name } } }
                                        ... on ProjectV2ItemFieldSingleSelectValue { name field { ... on ProjectV2FieldCommon { name } } }
                                        ... on ProjectV2ItemFieldTextValue { text field { ... on ProjectV2FieldCommon { name } } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            """;
        var request=HttpRequest.newBuilder(URI.create("https://api.github.com/graphql"))
            .timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+token)
            .header("User-Agent","DAS-Assessment").header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("query",query,"variables",Map.of("ids",ids)))))
            .build();
        try {
            var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
            try (var body=response.body()) {
                if (response.statusCode()!=200) throw new IllegalStateException("Projects APIを取得できません。");
                byte[] payload=body.readNBytes(2*1024*1024+1);
                if (payload.length>2*1024*1024) throw new IllegalStateException("Projects APIの応答容量上限を超過しました。");
                var result=json.readTree(payload);
                if (!result.path("errors").isEmpty() || !result.path("data").path("nodes").isArray()) {
                    throw new IllegalStateException("Projectsに対する読み取り権限を確認してください。");
                }
                return Optional.of(result.path("data").path("nodes"));
            }
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Projects APIの取得を中断しました。");
        } catch(java.io.IOException unavailable) {
            throw new IllegalStateException("Projects APIに接続できませんでした。");
        }
    }

    record Page(List<JsonNode> rows, boolean truncated) {}
    Page pages(Repo repo, String path, Map<String,?> filters, int limit) {
        List<JsonNode> results = new ArrayList<>();
        for (int page = 1; page<=limit; page++) {
            Map<String,Object> args = new HashMap<>(filters);
            args.put("per_page",100);
            args.put("page",page);
            JsonNode batch = get(repo,path,args);
            if (!batch.isArray()) throw new IllegalStateException("GitHubから想定外の応答が返りました。");
            batch.forEach(results::add);
            if (batch.size()<100) return new Page(results,false);
        }
        return new Page(results,true);
    }
}
