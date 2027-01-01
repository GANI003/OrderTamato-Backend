package com.tomatolive.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Real HTTP calls against the running test server. Bodies are Maps with snake_case keys (the wire contract),
 * a String (sent as-is) or byte[] (sent as-is, for signed webhooks). Never throws on 4xx/5xx.
 */
public final class TestApi {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient client;

    public TestApi(int port) {
        this.client = RestClient.builder()
                .requestFactory(new JdkClientHttpRequestFactory())
                .baseUrl("http://localhost:" + port)
                .build();
    }

    public Response get(String path, String token) {
        return send(HttpMethod.GET, path, token, null, Map.of());
    }

    public Response post(String path, String token, Object body) {
        return send(HttpMethod.POST, path, token, body, Map.of());
    }

    public Response post(String path, String token, Object body, Map<String, String> headers) {
        return send(HttpMethod.POST, path, token, body, headers);
    }

    public Response send(HttpMethod method, String path, String token, Object body, Map<String, String> headers) {
        RestClient.RequestBodySpec spec = client.method(method).uri(path).headers(h -> {
            if (token != null) {
                h.setBearerAuth(token);
            }
            headers.forEach(h::set);
        });
        if (body != null) {
            spec = spec.contentType(MediaType.APPLICATION_JSON).body(toBytes(body));
        }
        return spec.exchange((request, response) -> {
            HttpHeaders copy = new HttpHeaders();
            copy.putAll(response.getHeaders());
            return new Response(response.getStatusCode().value(), parse(response.getBody().readAllBytes()), copy);
        });
    }

    private static byte[] toBytes(Object body) {
        if (body instanceof byte[] bytes) {
            return bytes;
        }
        if (body instanceof String text) {
            return text.getBytes(StandardCharsets.UTF_8);
        }
        try {
            return JSON.writeValueAsBytes(body);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot serialise test body", e);
        }
    }

    private static JsonNode parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return NullNode.getInstance();
        }
        try {
            return JSON.readTree(bytes);
        } catch (IOException e) {
            return TextNode.valueOf(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    public record Response(int status, JsonNode body, HttpHeaders headers) {

        public String text(String field) {
            JsonNode node = body.get(field);
            return node == null || node.isNull() ? null : node.asText();
        }
    }
}
