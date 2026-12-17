package com.technoboost.ai;

/** A large-language-model backend. Implementations never see credentials outside environment variables. */
public interface AiProvider {

    record Completion(String text, String model, String stopReason) {
    }

    /** Short id: anthropic, openai, azure-openai. */
    String id();

    /** True when credentials and endpoint are present. */
    boolean configured();

    String model();

    Completion complete(String system, String user, int maxTokens);
}
