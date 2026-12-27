package com.tomatolive.payment.api;

import com.tomatolive.payment.application.PaymentEventParser;
import com.tomatolive.payment.application.PaymentService;
import com.tomatolive.payment.application.WebhookAck;
import com.tomatolive.payment.application.WebhookSignatureVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Payments")
public class PaymentWebhookController {

    private final WebhookSignatureVerifier verifier;
    private final PaymentEventParser parser;
    private final PaymentService payments;

    public PaymentWebhookController(
            WebhookSignatureVerifier verifier, PaymentEventParser parser, PaymentService payments) {
        this.verifier = verifier;
        this.parser = parser;
        this.payments = payments;
    }

    /** byte[] = the exact bytes received. Verify first, parse second. */
    @PostMapping(path = "/api/payments/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    @SecurityRequirements
    @Operation(summary = "Signed payment webhook (X-Signature: t=..,v1=..). Replays change nothing.")
    public WebhookAck receive(
            @RequestHeader(name = "X-Signature", required = false) String signature, @RequestBody byte[] rawBody) {
        verifier.verify(signature, rawBody);
        return payments.handle(parser.parse(rawBody));
    }
}
