package com.technoboost.ai;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

@Component
public class AzureOpenAiProvider extends OpenAiCompatibleProvider {

    public AzureOpenAiProvider(AiProperties props) {
        super(props);
    }

    @Override
    public String id() {
        return "azure-openai";
    }

    @Override
    public boolean configured() {
        AiProperties.Azure a = props.azureOpenai();
        return a != null && AiProperties.has(a.apiKey()) && AiProperties.has(a.endpoint()) && AiProperties.has(a.deployment());
    }

    @Override
    public String model() {
        return props.azureOpenai() == null ? "" : props.azureOpenai().deployment();
    }

    @Override
    protected String url() {
        AiProperties.Azure a = props.azureOpenai();
        return a.endpoint().replaceAll("/+$", "") + "/openai/deployments/" + a.deployment()
                + "/chat/completions?api-version=" + a.apiVersion();
    }

    @Override
    protected void auth(HttpHeaders h) {
        h.set("api-key", props.azureOpenai().apiKey());
    }

    @Override
    protected boolean sendModel() {
        return false;
    }
}
