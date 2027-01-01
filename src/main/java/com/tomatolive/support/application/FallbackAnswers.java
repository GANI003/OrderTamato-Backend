package com.tomatolive.support.application;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Template answers built only from facts, plus the guardrail that checks an LLM answer against the facts. */
public final class FallbackAnswers {

    private static final Map<String, String> LABELS = Map.of(
            "PLACED", "placed and waiting for the restaurant to confirm",
            "ACCEPTED", "accepted and being prepared by the restaurant",
            "READY", "ready at the restaurant",
            "PICKED_UP", "picked up and on the way to you",
            "DELIVERED", "delivered",
            "CANCELLED", "cancelled");

    /** Words that show an answer talks about the real status. */
    private static final Map<String, List<String>> STATUS_WORDS = Map.of(
            "PLACED", List.of("placed", "waiting for the restaurant", "not confirmed"),
            "ACCEPTED", List.of("accepted", "prepar", "confirmed", "cooking"),
            "READY", List.of("ready"),
            "PICKED_UP", List.of("picked up", "on the way", "on its way"),
            "DELIVERED", List.of("delivered"),
            "CANCELLED", List.of("cancel"));

    private FallbackAnswers() {}

    public static String label(String status) {
        return LABELS.getOrDefault(status, status.toLowerCase(Locale.ROOT));
    }

    public static String answer(OrderFacts f) {
        StringBuilder sb = new StringBuilder("Your order is ").append(label(f.status())).append(". ");
        if (f.delayReason() != DelayReason.ON_TIME
                && f.delayReason() != DelayReason.DELIVERED
                && f.delayReason() != DelayReason.CANCELLED) {
            sb.append(f.delayReason().description()).append(' ');
        }
        if (!"DELIVERED".equals(f.status()) && !"CANCELLED".equals(f.status())) {
            long minutes = Math.max(1, Math.round(f.etaSeconds() / 60.0));
            sb.append("Estimated arrival in about ").append(minutes).append(minutes == 1 ? " minute." : " minutes.");
        }
        return sb.toString().trim();
    }

    public static boolean mentionsStatus(String answer, String status) {
        String text = answer.toLowerCase(Locale.ROOT);
        return STATUS_WORDS.getOrDefault(status, List.of()).stream().anyMatch(text::contains);
    }

    /** True if the answer claims a final state (delivered/cancelled) that the database does not show. */
    public static boolean contradicts(String answer, String status) {
        String text = answer.toLowerCase(Locale.ROOT);
        boolean claimsDelivered = CLAIMS_DELIVERED.stream().anyMatch(text::contains);
        boolean claimsCancelled = CLAIMS_CANCELLED.stream().anyMatch(text::contains);
        return (claimsDelivered && !"DELIVERED".equals(status)) || (claimsCancelled && !"CANCELLED".equals(status));
    }

    private static final List<String> CLAIMS_DELIVERED =
            List.of("has been delivered", "was delivered", "is delivered", "already delivered", "got delivered");
    private static final List<String> CLAIMS_CANCELLED = List.of(
            "has been cancelled", "was cancelled", "is cancelled", "has been canceled", "was canceled", "is canceled");
}
