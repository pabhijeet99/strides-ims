package com.technoboost.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Bound from app.ai.*; secrets come only from environment variables (see application.yml). */
@ConfigurationProperties(prefix = "app.ai")
public record AiProperties(String provider, Anthropic anthropic, OpenAi openai, Azure azureOpenai, Integer timeoutSeconds) {

    public record Anthropic(String apiKey, String model) {
    }

    public record OpenAi(String apiKey, String model, String baseUrl) {
    }

    public record Azure(String apiKey, String endpoint, String deployment, String apiVersion) {
    }

    public int timeout() {
        return timeoutSeconds == null ? 60 : timeoutSeconds;
    }

    static boolean has(String s) {
        return s != null && !s.isBlank();
    }
}
