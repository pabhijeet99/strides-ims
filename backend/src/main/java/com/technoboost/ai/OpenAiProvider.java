package com.technoboost.ai;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

@Component
public class OpenAiProvider extends OpenAiCompatibleProvider {

    public OpenAiProvider(AiProperties props) {
        super(props);
    }

    @Override
    public String id() {
        return "openai";
    }

    @Override
    public boolean configured() {
        return props.openai() != null && AiProperties.has(props.openai().apiKey());
    }

    @Override
    public String model() {
        return props.openai() == null ? "" : props.openai().model();
    }

    @Override
    protected String url() {
        String base = props.openai().baseUrl() == null ? "https://api.openai.com/v1" : props.openai().baseUrl();
        return base.replaceAll("/+$", "") + "/chat/completions";
    }

    @Override
    protected void auth(HttpHeaders h) {
        h.setBearerAuth(props.openai().apiKey());
    }

    @Override
    protected boolean sendModel() {
        return true;
    }
}
