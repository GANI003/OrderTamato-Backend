package com.tomatolive.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Load simulator (G2): N moving riders, M orders, against any deployment.
 *
 *   mvn -q -f simulator/pom.xml compile exec:java -Dexec.args="--base=http://localhost:8080 --riders=100 --orders=200"
 *
 * Options: --base --riders --restaurants --orders --capacity --lat --lng --speedup --spread-seconds
 *          --timeout-minutes --accept-rate --secret
 * Exit code 0 = every order delivered and every invariant is zero.
 */
public final class Simulator {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final double RIDER_SPEED_KMPH = 25;

    private final Map<String, String> opts;
    private final String base;
    private final double speedup;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .executor(Executors.newVirtualThreadPerTaskExecutor())
            .build();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final Map<String, AtomicInteger> counters = new ConcurrentHashMap<>();
    private final Map<String, Long> readyAtMillis = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Long> assignLatencyMs = new ConcurrentLinkedQueue<>();
    private final Map<String, String> winnerByOrder = new ConcurrentHashMap<>();
    private final AtomicInteger delivered = new AtomicInteger();

    private Simulator(Map<String, String> opts) {
        this.opts = opts;
        this.base = opts.getOrDefault("base", "http://localhost:8080").replaceAll("/$", "");
        this.speedup = Double.parseDouble(opts.getOrDefault("speedup", "4"));
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new HashMap<>();
        for (String arg : args) {
            if (arg.startsWith("--") && arg.contains("=")) {
                opts.put(arg.substring(2, arg.indexOf('=')), arg.substring(arg.indexOf('=') + 1));
            }
        }
        System.exit(new Simulator(opts).run() ? 0 : 1);
    }

    private int intOpt(String key, int def) {
        return Integer.parseInt(opts.getOrDefault(key, String.valueOf(def)));
    }

    private double dblOpt(String key, double def) {
        return Double.parseDouble(opts.getOrDefault(key, String.valueOf(def)));
    }

    private boolean run() throws Exception {
        int riders = intOpt("riders", 100);
        int restaurants = intOpt("restaurants", 20);
        int orders = intOpt("orders", 200);
        double lat = dblOpt("lat", 13.0827);
        double lng = dblOpt("lng", 80.2707);
        long started = System.currentTimeMillis();

        log("Creating %d riders, %d restaurants, %d customers at %s ...", riders, restaurants, orders, base);
        String actorsBody = JSON.writeValueAsString(Map.of(
                "riders", riders, "restaurants", restaurants, "customers", orders, "admins", 1,
                "near", Map.of("lat", lat, "lng", lng), "rider_capacity", intOpt("capacity", 2)));
        Resp actorsResp = send("POST", "/api/eval/actors", null, actorsBody, Map.of());
        if (actorsResp.status != 200) {
            log("Eval endpoint failed (%d): %s  -> is EVAL_ENABLED=true on the server?", actorsResp.status, actorsResp.body);
            return false;
        }
        JsonNode actors = actorsResp.json();
        String adminToken = actors.path("admins").path(0).path("token").asText(null);

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (JsonNode rider : actors.get("riders")) {
                pool.submit(() -> riderAgent(rider.get("id").asText(), rider.get("token").asText(), lat, lng));
            }
            long spreadMs = (long) (dblOpt("spread-seconds", 60) * 1000);
            for (int i = 0; i < orders; i++) {
                JsonNode customer = actors.get("customers").get(i);
                JsonNode restaurant = actors.get("restaurants").get(i % restaurants);
                long delay = orders <= 1 ? 0 : spreadMs * i / (orders - 1);
                boolean observe = i < 5;
                pool.submit(() -> orderAgent(customer, restaurant, delay, observe));
            }

            long deadline = started + Duration.ofMinutes(intOpt("timeout-minutes", 10)).toMillis();
            while (delivered.get() < orders && System.currentTimeMillis() < deadline) {
                Thread.sleep(5000);
                log("progress: delivered %d/%d, ready %d, accepted %d, conflicts %d, errors %d",
                        delivered.get(), orders, count("ready"), count("accept_200"), count("accept_409"), count("errors"));
            }
            running.set(false);
            pool.shutdownNow();
        }
        return report(orders, adminToken, started);
    }

    // ---------------------------------------------------------------- order lifecycle

    private void orderAgent(JsonNode customer, JsonNode restaurant, long delayMs, boolean observe) {
        try {
            Thread.sleep(delayMs);
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            String customerToken = customer.get("token").asText();
            String restaurantToken = restaurant.get("token").asText();
            String key = "sim-" + UUID.randomUUID();
            String body = JSON.writeValueAsString(Map.of(
                    "restaurant_id", restaurant.get("id").asText(),
                    "items", List.of(Map.of("name", "Biryani", "qty", 1, "price", 180),
                            Map.of("name", "Lassi", "qty", 1, "price", 70))));

            Resp created = send("POST", "/api/orders", customerToken, body, Map.of("Idempotency-Key", key));
            if (created.status != 201) {
                fail("create", created);
                return;
            }
            String orderId = created.json().get("id").asText();
            inc("created");
            if (rnd.nextDouble() < 0.1) { // client retry with the same key
                Resp retry = send("POST", "/api/orders", customerToken, body, Map.of("Idempotency-Key", key));
                inc(orderId.equals(retry.json().path("id").asText()) ? "idempotency_ok" : "idempotency_BROKEN");
            }
            if (observe) {
                Thread.ofVirtual().start(() -> observe(orderId, customerToken));
            }

            String payload = "{\"id\":\"evt_" + UUID.randomUUID() + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                    + orderId + "\",\"amount\":250}}";
            if (rnd.nextDouble() < 0.05) { // forged
                Resp forged = webhook(payload, "t=" + (System.currentTimeMillis() / 1000) + ",v1=deadbeef");
                inc(forged.status == 401 ? "forged_rejected" : "forged_ACCEPTED");
            }
            String signature = sign(payload);
            Resp paid = webhook(payload, signature);
            if (paid.status != 200) {
                fail("webhook", paid);
                return;
            }
            if (rnd.nextDouble() < 0.1) { // replay
                Resp replay = webhook(payload, signature);
                inc(replay.json().path("duplicate").asBoolean() ? "replay_ignored" : "replay_APPLIED");
            }

            Resp accepted = status(restaurantToken, orderId, "ACCEPTED");
            if (accepted.status != 200) {
                fail("accept_by_restaurant", accepted);
                return;
            }
            Thread.sleep((long) (rnd.nextLong(5000, 20000) / speedup));
            Resp ready = status(restaurantToken, orderId, "READY");
            if (ready.status != 200) {
                fail("ready", ready);
                return;
            }
            readyAtMillis.put(orderId, System.currentTimeMillis());
            inc("ready");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            inc("errors");
        }
    }

    // ---------------------------------------------------------------- rider behaviour

    private void riderAgent(String riderId, String token, double lat, double lng) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double[] pos = jitter(lat, lng, 3.0);
        List<Task> tasks = new ArrayList<>();
        Set<String> seenOffers = new HashSet<>();
        long lastPing = 0;
        long lastPoll = 0;
        long lastMove = System.currentTimeMillis();
        double acceptRate = dblOpt("accept-rate", 0.85);

        while (running.get()) {
            try {
                long now = System.currentTimeMillis();
                if (!tasks.isEmpty()) {
                    Task task = tasks.get(0);
                    double[] target = task.pickedUp ? task.drop : task.pickup;
                    double stepKm = RIDER_SPEED_KMPH * ((now - lastMove) / 3_600_000.0) * speedup;
                    pos = moveToward(pos, target, stepKm);
                    if (distanceKm(pos, target) < 0.05) {
                        String next = task.pickedUp ? "DELIVERED" : "PICKED_UP";
                        Resp r = status(token, task.orderId, next);
                        if (r.status == 200) {
                            if (task.pickedUp) {
                                tasks.remove(0);
                                delivered.incrementAndGet();
                            } else {
                                task.pickedUp = true;
                            }
                        } else {
                            fail("rider_" + next, r);
                            tasks.remove(0);
                        }
                    }
                }
                lastMove = now;

                if (now - lastPing >= Math.max(1000, (long) (5000 / speedup))) {
                    Resp ping = send("POST", "/api/riders/" + riderId + "/location", token,
                            "{\"lat\":" + pos[0] + ",\"lng\":" + pos[1] + "}", Map.of());
                    if (ping.status != 200) {
                        fail("ping", ping);
                    }
                    lastPing = now;
                }

                if (now - lastPoll >= 1000) {
                    lastPoll = now;
                    Resp offers = send("GET", "/api/riders/" + riderId + "/offers", token, null, Map.of());
                    if (offers.status == 200) {
                        for (JsonNode offer : offers.json().path("offers")) {
                            String offerId = offer.get("offer_id").asText();
                            if (!seenOffers.add(offerId)) {
                                continue;
                            }
                            inc("offers_seen");
                            if (rnd.nextDouble() > acceptRate) {
                                inc("offers_ignored"); // let it time out: exercises the 30 s re-offer
                                continue;
                            }
                            Thread.sleep((long) (rnd.nextLong(500, 4000) / speedup));
                            String orderId = offer.get("order_id").asText();
                            Resp r = send("POST", "/api/riders/" + riderId + "/offers/" + offerId + "/accept", token,
                                    "{}", Map.of());
                            if (r.status == 200) {
                                inc("accept_200");
                                if (winnerByOrder.putIfAbsent(orderId, riderId) != null) {
                                    inc("DOUBLE_ASSIGNMENT_SEEN_BY_CLIENT");
                                }
                                Long readyAt = readyAtMillis.get(orderId);
                                if (readyAt != null) {
                                    assignLatencyMs.add(System.currentTimeMillis() - readyAt);
                                }
                                JsonNode order = send("GET", "/api/orders/" + orderId, token, null, Map.of()).json();
                                tasks.add(new Task(orderId, point(order.path("pickup"), pos), point(order.path("drop"), pos)));
                            } else if (r.status == 409) {
                                inc("accept_409");
                            } else {
                                fail("accept", r);
                            }
                        }
                    }
                }
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                inc("errors");
            }
        }
    }

    private void observe(String orderId, String token) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/api/orders/" + orderId + "/track"))
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + token)
                .build();
        Set<Long> etas = new HashSet<>();
        try {
            http.send(request, HttpResponse.BodyHandlers.ofLines()).body()
                    .takeWhile(line -> running.get())
                    .filter(line -> line.startsWith("data:"))
                    .forEach(line -> {
                        inc("sse_events");
                        try {
                            JsonNode e = JSON.readTree(line.substring(5).trim());
                            if (e.has("eta_seconds") && etas.add(e.get("eta_seconds").asLong()) && etas.size() > 1) {
                                inc("sse_eta_changes");
                            }
                        } catch (Exception ignored) {
                            // not JSON
                        }
                    });
        } catch (Exception ignored) {
            // stream closed
        }
    }

    // ---------------------------------------------------------------- report

    private boolean report(int orders, String adminToken, long started) throws Exception {
        List<Long> latencies = new ArrayList<>(assignLatencyMs);
        latencies.sort(Long::compare);
        System.out.println();
        System.out.println("================ SIMULATION REPORT ================");
        System.out.printf("duration                 : %d s%n", (System.currentTimeMillis() - started) / 1000);
        System.out.printf("orders delivered         : %d / %d%n", delivered.get(), orders);
        System.out.printf("READY -> assigned  p50/p95: %d ms / %d ms%n", pct(latencies, 50), pct(latencies, 95));
        new java.util.TreeMap<>(counters).forEach((k, v) -> System.out.printf("%-25s: %d%n", k, v.get()));

        boolean invariantsOk = false;
        if (adminToken != null) {
            Resp inv = send("GET", "/api/admin/invariants", adminToken, null, Map.of());
            System.out.println("invariants               : " + inv.body);
            invariantsOk = inv.status == 200 && inv.json().path("ok").asBoolean();
            System.out.println("stats                    : "
                    + send("GET", "/api/admin/stats", adminToken, null, Map.of()).body);
        }
        boolean ok = invariantsOk
                && delivered.get() == orders
                && count("DOUBLE_ASSIGNMENT_SEEN_BY_CLIENT") == 0
                && count("idempotency_BROKEN") == 0
                && count("replay_APPLIED") == 0
                && count("forged_ACCEPTED") == 0;
        System.out.println("RESULT                   : " + (ok ? "PASS" : "FAIL"));
        System.out.println("===================================================");
        return ok;
    }

    private static long pct(List<Long> sorted, int p) {
        if (sorted.isEmpty()) {
            return 0;
        }
        return sorted.get(Math.min(sorted.size() - 1, (int) Math.ceil(p / 100.0 * sorted.size()) - 1));
    }

    // ---------------------------------------------------------------- HTTP helpers

    private record Resp(int status, String body) {
        JsonNode json() {
            try {
                return JSON.readTree(body == null || body.isBlank() ? "{}" : body);
            } catch (Exception e) {
                return JSON.createObjectNode();
            }
        }
    }

    private Resp send(String method, String path, String token, String body, Map<String, String> headers) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20));
            if (token != null) {
                b.header("Authorization", "Bearer " + token);
            }
            headers.forEach(b::header);
            if (body != null) {
                b.header("Content-Type", "application/json");
                b.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 429) {
                inc("http_429");
            }
            return new Resp(r.statusCode(), r.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Resp(-1, "interrupted");
        } catch (Exception e) {
            inc("network_errors");
            return new Resp(-1, e.getMessage());
        }
    }

    private Resp status(String token, String orderId, String status) {
        return send("POST", "/api/orders/" + orderId + "/status", token, "{\"status\":\"" + status + "\"}", Map.of());
    }

    private Resp webhook(String payload, String signature) {
        return send("POST", "/api/payments/webhook", null, payload, Map.of("X-Signature", signature));
    }

    private String sign(String payload) throws Exception {
        String secret = opts.getOrDefault("secret", "whsec_aiopen_r2_test");
        long t = System.currentTimeMillis() / 1000;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal((t + "." + payload).getBytes(StandardCharsets.UTF_8));
        return "t=" + t + ",v1=" + java.util.HexFormat.of().formatHex(digest);
    }

    private void fail(String step, Resp r) {
        inc("fail_" + step + "_" + r.status);
    }

    private void inc(String key) {
        counters.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
    }

    private int count(String key) {
        AtomicInteger c = counters.get(key);
        return c == null ? 0 : c.get();
    }

    private static void log(String format, Object... args) {
        System.out.printf("[sim] " + format + "%n", args);
    }

    // ---------------------------------------------------------------- geometry

    private static final class Task {
        final String orderId;
        final double[] pickup;
        final double[] drop;
        boolean pickedUp;

        Task(String orderId, double[] pickup, double[] drop) {
            this.orderId = orderId;
            this.pickup = pickup;
            this.drop = drop;
        }
    }

    private static double[] point(JsonNode node, double[] fallback) {
        if (node == null || !node.has("lat")) {
            return fallback.clone();
        }
        return new double[] {node.get("lat").asDouble(), node.get("lng").asDouble()};
    }

    private static double[] jitter(double lat, double lng, double maxKm) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double d = maxKm * Math.sqrt(r.nextDouble());
        double bearing = r.nextDouble(0, 2 * Math.PI);
        return new double[] {
            lat + d / 111.32 * Math.cos(bearing), lng + d / (111.32 * Math.cos(Math.toRadians(lat))) * Math.sin(bearing)
        };
    }

    private static double distanceKm(double[] a, double[] b) {
        double dLat = Math.toRadians(b[0] - a[0]);
        double dLng = Math.toRadians(b[1] - a[1]);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a[0])) * Math.cos(Math.toRadians(b[0])) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * 6371.0 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    private static double[] moveToward(double[] from, double[] to, double stepKm) {
        double total = distanceKm(from, to);
        if (total <= stepKm || total == 0) {
            return to.clone();
        }
        double f = stepKm / total;
        return new double[] {from[0] + (to[0] - from[0]) * f, from[1] + (to[1] - from[1]) * f};
    }
}
