package com.tomatolive.support.llm;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Any OpenAI-compatible chat completions API with tool calling (e.g. Groq, Gemini's OpenAI endpoint). */
@ConfigurationProperties(prefix = "app.support")
public record LlmProperties(
        String llmBaseUrl,
        String llmApiKey,
        String llmModel,
        @DefaultValue("8s") Duration timeout,
        @DefaultValue("4") int maxToolRounds) {

    public boolean configured() {
        return hasText(llmBaseUrl) && hasText(llmApiKey) && hasText(llmModel);
    }

    public String baseUrlOrDefault() {
        if (!hasText(llmBaseUrl)) {
            return "http://localhost";
        }
        return llmBaseUrl.endsWith("/") ? llmBaseUrl.substring(0, llmBaseUrl.length() - 1) : llmBaseUrl;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
