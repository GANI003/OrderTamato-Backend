package com.tomatolive.support.llm;

public interface LlmClient {

    boolean isConfigured();

    LlmResult chat(String systemPrompt, String userMessage, ToolBox tools);
}
