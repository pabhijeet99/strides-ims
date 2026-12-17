package com.technoboost.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.MessageCreateParams;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.stream.Collectors;

/**
 * Claude via the official Anthropic Java SDK. Server-side refusal fallbacks are
 * enabled (beta server-side-fallback-2026-07-01, "default" routing) so a request
 * declined by a safety classifier is retried on a fallback model by the API.
 */
@Component
public class AnthropicProvider implements AiProvider {

    private final AiProperties props;
    private volatile AnthropicClient client;

    public AnthropicProvider(AiProperties props) {
        this.props = props;
    }

    @Override
    public String id() {
        return "anthropic";
    }

    @Override
    public boolean configured() {
        return props.anthropic() != null && AiProperties.has(props.anthropic().apiKey());
    }

    @Override
    public String model() {
        return props.anthropic() != null && AiProperties.has(props.anthropic().model())
                ? props.anthropic().model() : "claude-opus-5-5";
    }

    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    client = AnthropicOkHttpClient.builder()
                            .apiKey(props.anthropic().apiKey())
                            .timeout(Duration.ofSeconds(props.timeout()))
                            .maxRetries(2)
                            .build();
                }
            }
        }
        return client;
    }

    @Override
    public Completion complete(String system, String user, int maxTokens) {
        MessageCreateParams params = MessageCreateParams.builder()
                .model(model())
                .maxTokens(maxTokens)
                .system(system)
                .addUserMessage(user)
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
                .fallbacksDefault()
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .build();
        BetaMessage msg = client().beta().messages().create(params);
        String stop = msg.stopReason().map(Object::toString).orElse(null);
        if (msg.stopReason().filter(BetaStopReason.REFUSAL::equals).isPresent()) {
            return new Completion("The AI provider declined to answer this request.", msg.model().toString(), stop);
        }
        String text = msg.content().stream()
                .flatMap(b -> b.text().stream())
                .map(t -> t.text())
                .collect(Collectors.joining("\n"));
        return new Completion(text, msg.model().toString(), stop);
    }
}
