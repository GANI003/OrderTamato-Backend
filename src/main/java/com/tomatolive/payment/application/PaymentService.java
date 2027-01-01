package com.tomatolive.payment.application;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.order.application.OrderService;
import com.tomatolive.order.domain.PaymentOutcome;
import com.tomatolive.payment.infrastructure.PaymentEventRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentEventRepository paymentEvents;
    private final OrderService orders;
    private final PaymentProperties props;

    public PaymentService(PaymentEventRepository paymentEvents, OrderService orders, PaymentProperties props) {
        this.paymentEvents = paymentEvents;
        this.orders = orders;
        this.props = props;
    }

    /** One transaction: dedupe row + order change commit together, or not at all. */
    @Transactional
    public WebhookAck handle(PaymentEvent event) {
        if (!paymentEvents.insertIfAbsent(event)) {
            log.info("Duplicate payment event {} ignored", event.id());
            return WebhookAck.duplicateEvent();
        }
        PaymentOutcome outcome = switch (event.type()) {
            case "payment.succeeded" -> orders.applyPaymentSucceeded(
                    requireOrderId(event), event.amount(), event.id(), props.autoAcceptOnPayment());
            case "payment.failed" -> orders.applyPaymentFailed(requireOrderId(event), event.id());
            default -> PaymentOutcome.IGNORED;
        };
        paymentEvents.setOutcome(event.id(), outcome.name());
        log.info("Payment event {} ({}) -> {}", event.id(), event.type(), outcome);
        return WebhookAck.processed(outcome.name());
    }

    private static UUID requireOrderId(PaymentEvent event) {
        if (event.orderId() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "data.order_id is required");
        }
        return event.orderId();
    }
}
