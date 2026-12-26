package com.tomatolive.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Minimal SSE reader for tests: collects the JSON of every "data:" line. */
public final class SseTestClient implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final BlockingQueue<JsonNode> events = new LinkedBlockingQueue<>();
    private final CompletableFuture<HttpResponse<Stream<String>>> response;
    private volatile int status = -1;

    public SseTestClient(String url, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).header("Accept", "text/event-stream");
        if (token != null && !token.isBlank()) {
            builder.header("Authorization", "Bearer " + token);
        }
        HttpRequest request = builder.GET().build();
        this.response = HttpClient.newHttpClient().sendAsync(request, HttpResponse.BodyHandlers.ofLines());
        Thread.ofVirtual().start(() -> {
            try {
                HttpResponse<Stream<String>> r = response.get(10, TimeUnit.SECONDS);
                status = r.statusCode();
                r.body().filter(line -> line.startsWith("data:")).forEach(line -> {
                    try {
                        events.add(JSON.readTree(line.substring(5).trim()));
                    } catch (Exception ignored) {
                        // not JSON: ignore
                    }
                });
            } catch (Exception ignored) {
                // stream closed
            }
        });
    }

    public int status() {
        return status;
    }

    /** Waits for the next event matching the predicate (other events are skipped). */
    public Optional<JsonNode> next(Predicate<JsonNode> matcher, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            JsonNode e = events.poll(50, TimeUnit.MILLISECONDS);
            if (e != null && matcher.test(e)) {
                return Optional.of(e);
            }
        }
        return Optional.empty();
    }

    public static Predicate<JsonNode> type(String type) {
        return e -> type.equals(e.path("type").asText());
    }

    @Override
    public void close() {
        response.cancel(true);
    }
}
