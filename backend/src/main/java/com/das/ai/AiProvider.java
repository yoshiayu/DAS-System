package com.das.ai;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.*;

@Component
class AiProvider {
    private static final Map<String,Object> SCHEMA = Map.of(
        "type","object","additionalProperties",false,
        "required",List.of("grade","reason","evidenceIds"),
        "properties",Map.of(
            "grade",Map.of("type",List.of("string","null")),
            "reason",Map.of("type","string"),
            "evidenceIds",Map.of("type","array","items",Map.of("type","integer")),
            "confirmedFacts",strings(),"missingInformation",strings(),"uncertainties",strings(),
            "strengths",strings(),"improvementSuggestions",strings()
        )
    );

    private static Map<String,Object> strings() {
        return Map.of("type","array","items",Map.of("type","string"));
    }

    private final String provider;
    private final String model;
    private final String key;
    private final String ollama;
    private final ObjectMapper json;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    AiProvider(@Value("${das.ai-provider}") String provider,@Value("${das.openai-model}") String openaiModel,
               @Value("${das.ollama-model}") String ollamaModel,@Value("${das.openai-key}") String key,
               @Value("${das.ollama-url}") String ollama,ObjectMapper json) {
        this.provider=provider;
        this.model=provider.equals("openai")?openaiModel:ollamaModel;
        this.key=key;
        this.ollama=ollama;
        this.json=json;
    }

    String name() { return provider; }
    String model() { return model; }
    boolean enabled() { return Set.of("ollama","openai").contains(provider) && !model.isBlank() && (!cloud() || !key.isBlank()); }
    boolean cloud() { return provider.equals("openai"); }

    String request(String prompt) throws java.io.IOException, InterruptedException {
        boolean cloud = provider.equals("openai");
        URI origin = cloud ? null : URI.create(ollama);
        if (!cloud && (!"http".equals(origin.getScheme()) || origin.getUserInfo()!=null || origin.getHost()==null ||
                !Set.of("localhost","127.0.0.1","::1","[::1]","ollama","host.docker.internal").contains(origin.getHost()))) {
            throw new IllegalStateException("Ollamaの接続先はローカルアドレスを設定してください。");
        }
        URI uri = cloud ? URI.create("https://api.openai.com/v1/chat/completions") : origin.resolve("/api/generate");
        var body = cloud
            ? Map.of("model",model,"messages",List.of(Map.of("role","user","content",prompt)),
                "response_format",Map.of("type","json_object"))
            : Map.of("model",model,"prompt",prompt,"format",SCHEMA,"stream",false,"options",Map.of("temperature",0,"num_predict",768));
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(120)).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (cloud) request.header("Authorization","Bearer "+key);
        var response = http.send(request.build(),HttpResponse.BodyHandlers.ofInputStream());
        try (var stream = response.body()) {
            if (response.statusCode()!=200) throw new IllegalStateException("AIの応答がありません。");
            var bytes = stream.readNBytes(1024*1024+1);
            if (bytes.length>1024*1024) throw new IllegalStateException("AI応答が上限を超えました。");
            JsonNode result=json.readTree(bytes);
            return cloud ? result.path("choices").path(0).path("message").path("content").asString()
                : result.path("response").asString();
        }
    }
}
