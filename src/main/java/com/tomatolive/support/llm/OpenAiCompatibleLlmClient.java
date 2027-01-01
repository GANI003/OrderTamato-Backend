package com.tomatolive.support.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * The tool-calling loop, written by hand so it is easy to explain:
 * send messages + tool definitions -> if the model asks for tools, run them and send the results back -> repeat
 * until the model answers in text (max N rounds).
 */
@Component
public class OpenAiCompatibleLlmClient implements LlmClient {

    private final LlmProperties props;
    private final ObjectMapper json = new ObjectMapper(); // plain mapper: provider field names stay untouched
    private final RestClient http;

    public OpenAiCompatibleLlmClient(LlmProperties props) {
        this.props = props;
        HttpClient client = HttpClient.newBuilder().connectTimeout(props.timeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(props.timeout());
        this.http = RestClient.builder().requestFactory(factory).baseUrl(props.baseUrlOrDefault()).build();
    }

    @Override
    public boolean isConfigured() {
        return props.configured();
    }

    @Override
    public LlmResult chat(String systemPrompt, String userMessage, ToolBox tools) {
        ArrayNode messages = json.createArrayNode();
        messages.addObject().put("role", "system").put("content", systemPrompt);
        messages.addObject().put("role", "user").put("content", userMessage);
        List<String> called = new ArrayList<>();

        for (int round = 0; round < props.maxToolRounds(); round++) {
            ObjectNode body = json.createObjectNode();
            body.put("model", props.llmModel());
            body.set("messages", messages);
            body.set("tools", tools.definitions());
            body.put("tool_choice", "auto");
            body.put("temperature", 0);

            JsonNode message = post(body).path("choices").path(0).path("message");
            JsonNode toolCalls = message.path("tool_calls");
            if (toolCalls.isArray() && !toolCalls.isEmpty()) {
                messages.add(message); // the assistant turn that requested the tools
                for (JsonNode call : toolCalls) {
                    String name = call.path("function").path("name").asText();
                    String arguments = call.path("function").path("arguments").asText("{}");
                    called.add(name);
                    messages.addObject()
                            .put("role", "tool")
                            .put("tool_call_id", call.path("id").asText())
                            .put("content", tools.execute(name, arguments));
                }
                continue;
            }
            String content = message.path("content").isTextual() ? message.path("content").asText() : null;
            return new LlmResult(content, called);
        }
        return new LlmResult(null, called);
    }

    private JsonNode post(ObjectNode body) {
        try {
            String response = http.post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + props.llmApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.writeValueAsString(body))
                    .retrieve()
                    .body(String.class);
            return json.readTree(response == null ? "{}" : response);
        } catch (Exception e) {
            throw new IllegalStateException("LLM request failed: " + e.getMessage(), e);
        }
    }
}
