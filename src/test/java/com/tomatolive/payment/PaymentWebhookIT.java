package com.tomatolive.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.Signatures;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** M6: forged -> rejected, replay -> no change, signature over the raw bytes. */
class PaymentWebhookIT extends AbstractIntegrationTest {

    private Actors a;
    private UUID orderId;

    @BeforeEach
    void createOrder() {
        a = actors.create(0, 1, 1, 0, 2);
        orderId = placeOrder(a.customer(0), a.restaurant(0));
    }

    @Test
    void validSignature_marksOrderPaid() {
        TestApi.Response r = pay(orderId, "250");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("outcome")).isEqualTo("APPLIED");
        assertThat(paymentStatus()).isEqualTo("PAID");
    }

    @Test
    void wrongSecret_returns401_andChangesNothing() {
        byte[] body = paymentBody("evt_" + UUID.randomUUID(), orderId, "250");
        TestApi.Response r = sendWebhook(body, Signatures.header("whsec_wrong", now(), body));
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.text("code")).isEqualTo("INVALID_SIGNATURE");
        assertThat(paymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void bodyChangedAfterSigning_returns401() {
        byte[] signed = paymentBody("evt_" + UUID.randomUUID(), orderId, "1");
        byte[] sent = paymentBody("evt_" + UUID.randomUUID(), orderId, "250");
        assertThat(sendWebhook(sent, Signatures.header(WEBHOOK_SECRET, now(), signed)).status()).isEqualTo(401);
    }

    @Test
    void oldTimestamp_returns401Stale() {
        byte[] body = paymentBody("evt_" + UUID.randomUUID(), orderId, "250");
        TestApi.Response r = sendWebhook(body, Signatures.header(WEBHOOK_SECRET, now() - 301, body));
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.text("code")).isEqualTo("STALE_SIGNATURE");
    }

    @Test
    void futureTimestamp_returns401Stale() {
        byte[] body = paymentBody("evt_" + UUID.randomUUID(), orderId, "250");
        assertThat(sendWebhook(body, Signatures.header(WEBHOOK_SECRET, now() + 301, body)).status()).isEqualTo(401);
    }

    @Test
    void missingOrMalformedHeader_returns401() {
        byte[] body = paymentBody("evt_" + UUID.randomUUID(), orderId, "250");
        assertThat(sendWebhook(body, null).status()).isEqualTo(401);
        assertThat(sendWebhook(body, "garbage").status()).isEqualTo(401);
        assertThat(sendWebhook(body, "t=abc,v1=00").status()).isEqualTo(401);
    }

    @Test
    void replayedEventId_returnsDuplicate_andChangesNothing() {
        String eventId = "evt_" + UUID.randomUUID();
        byte[] body = paymentBody(eventId, orderId, "250");
        assertThat(sendWebhook(body, Signatures.header(WEBHOOK_SECRET, now(), body)).text("outcome")).isEqualTo("APPLIED");

        // re-signed with a fresh timestamp: valid signature, same event id
        TestApi.Response replay = sendWebhook(body, Signatures.header(WEBHOOK_SECRET, now() + 1, body));

        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.body().get("duplicate").asBoolean()).isTrue();
        assertThat(countEvents(eventId)).isEqualTo(1);
        assertThat(countPaidEvents()).isEqualTo(1);
    }

    @Test
    void identicalEventsInParallel_areAppliedOnce() throws Exception {
        String eventId = "evt_" + UUID.randomUUID();
        byte[] body = paymentBody(eventId, orderId, "250");
        String header = Signatures.header(WEBHOOK_SECRET, now(), body);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<TestApi.Response>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return sendWebhook(body, header);
                }));
            }
            go.countDown();
        }
        long applied = futures.stream().map(PaymentWebhookIT::join)
                .filter(r -> "APPLIED".equals(r.text("outcome")))
                .count();
        assertThat(applied).isEqualTo(1);
        assertThat(countPaidEvents()).isEqualTo(1);
    }

    @Test
    void amountMismatch_doesNotMarkPaid() {
        TestApi.Response r = pay(orderId, "1");
        assertThat(r.text("outcome")).isEqualTo("AMOUNT_MISMATCH");
        assertThat(paymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void signatureIsCheckedOnRawBytes_notOnReserialisedJson() {
        String raw = "{\n  \"type\" : \"payment.succeeded\",\n  \"data\": { \"amount\": 250.0, \"order_id\": \"" + orderId
                + "\" },\n  \"id\":   \"evt_" + UUID.randomUUID() + "\"\n}";
        byte[] body = raw.getBytes(StandardCharsets.UTF_8);
        TestApi.Response r = sendWebhook(body, Signatures.header(WEBHOOK_SECRET, now(), body));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("outcome")).isEqualTo("APPLIED");
    }

    @Test
    void unknownOrder_returns404_andEventIsNotStored() {
        String eventId = "evt_" + UUID.randomUUID();
        byte[] body = paymentBody(eventId, UUID.randomUUID(), "250");
        assertThat(sendWebhook(body, Signatures.header(WEBHOOK_SECRET, now(), body)).status()).isEqualTo(404);
        assertThat(countEvents(eventId)).isZero(); // rolled back, so a later retry can still succeed
    }

    private String paymentStatus() {
        return jdbc.sql("SELECT payment_status FROM orders WHERE id = :id").param("id", orderId).query(String.class).single();
    }

    private long countEvents(String eventId) {
        return jdbc.sql("SELECT count(*) FROM payment_events WHERE event_id = :id")
                .param("id", eventId)
                .query(Long.class)
                .single();
    }

    private long countPaidEvents() {
        return jdbc.sql("SELECT count(*) FROM order_events WHERE order_id = :id AND type = 'PAID'")
                .param("id", orderId)
                .query(Long.class)
                .single();
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    private static <T> T join(Future<T> future) {
        try {
            return future.get();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
