package com.tomatolive.tracking.application;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** In-memory registry of open SSE streams per order (fine for one deployable; Redis pub/sub for many). */
@Component
public class TrackingHub {

    private static final long STREAM_TIMEOUT_MS = Duration.ofMinutes(30).toMillis();

    private final Map<UUID, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public SseEmitter subscribe(UUID orderId, TrackingEvent snapshot) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        subscribers.computeIfAbsent(orderId, k -> ConcurrentHashMap.newKeySet()).add(emitter);
        Runnable remove = () -> unsubscribe(orderId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        send(emitter, snapshot);
        return emitter;
    }

    public void publish(UUID orderId, TrackingEvent event) {
        for (SseEmitter emitter : subscribers.getOrDefault(orderId, Set.of())) {
            send(emitter, event);
        }
    }

    public void complete(UUID orderId) {
        Set<SseEmitter> emitters = subscribers.remove(orderId);
        if (emitters != null) {
            emitters.forEach(SseEmitter::complete);
        }
    }

    public boolean hasSubscribers(UUID orderId) {
        Set<SseEmitter> set = subscribers.get(orderId);
        return set != null && !set.isEmpty();
    }

    public boolean hasAnySubscribers() {
        return !subscribers.isEmpty();
    }

    /** Comment lines keep proxies and load balancers from closing idle streams. */
    @Scheduled(fixedDelay = 15000)
    public void heartbeat() {
        subscribers.forEach((orderId, emitters) -> emitters.forEach(emitter -> {
            try {
                emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException e) {
                emitter.completeWithError(e);
            }
        }));
    }

    private void send(SseEmitter emitter, TrackingEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .id(Long.toString(sequence.incrementAndGet()))
                    .data(event, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            emitter.completeWithError(e);
        }
    }

    private void unsubscribe(UUID orderId, SseEmitter emitter) {
        Set<SseEmitter> set = subscribers.get(orderId);
        if (set != null) {
            set.remove(emitter);
            if (set.isEmpty()) {
                subscribers.remove(orderId, set);
            }
        }
    }
}
