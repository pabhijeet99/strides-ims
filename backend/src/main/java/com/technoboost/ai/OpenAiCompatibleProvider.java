package com.technoboost.ai;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/** Shared chat-completions call for OpenAI and Azure OpenAI (plain HTTPS, no extra SDK). */
abstract class OpenAiCompatibleProvider implements AiProvider {

    protected final AiProperties props;

    protected OpenAiCompatibleProvider(AiProperties props) {
        this.props = props;
    }

    protected abstract String url();

    protected abstract void auth(org.springframework.http.HttpHeaders h);

    protected abstract boolean sendModel();

    @SuppressWarnings("unchecked")
    @Override
    public Completion complete(String system, String user, int maxTokens) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(10_000);
        f.setReadTimeout(props.timeout() * 1000);
        RestClient rc = RestClient.builder().requestFactory(f).build();
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        if (sendModel()) body.put("model", model());
        body.put("max_tokens", maxTokens);
        body.put("messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user)));
        Map<String, Object> resp = rc.post().uri(url()).headers(this::auth).body(body).retrieve().body(Map.class);
        if (resp == null) throw new IllegalStateException("Empty response from " + id());
        List<Map<String, Object>> choices = (List<Map<String, Object>>) resp.get("choices");
        Map<String, Object> first = choices == null || choices.isEmpty() ? Map.of() : choices.get(0);
        Map<String, Object> message = (Map<String, Object>) first.getOrDefault("message", Map.of());
        return new Completion(String.valueOf(message.getOrDefault("content", "")),
                String.valueOf(resp.getOrDefault("model", model())), String.valueOf(first.get("finish_reason")));
    }
}
