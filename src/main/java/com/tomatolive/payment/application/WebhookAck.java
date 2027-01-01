package com.tomatolive.payment.application;

import com.fasterxml.jackson.annotation.JsonInclude;

/** {"received":true,"outcome":"APPLIED"} or, for a replayed event id, {"received":true,"duplicate":true}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebhookAck(boolean received, Boolean duplicate, String outcome) {

    public static WebhookAck duplicateEvent() {
        return new WebhookAck(true, true, null);
    }

    public static WebhookAck processed(String outcome) {
        return new WebhookAck(true, null, outcome);
    }
}
