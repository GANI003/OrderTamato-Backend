package com.tomatolive.payment.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Parses {"id","type","data":{"order_id","amount"}} — only AFTER the signature was verified. */
@Component
public class PaymentEventParser {

    private static final int MAX_ID_LENGTH = 255;

    private final ObjectMapper objectMapper;

    public PaymentEventParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public PaymentEvent parse(byte[] rawBody) {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (IOException e) {
            throw new ApiException(ErrorCode.MALFORMED_JSON, "Webhook body is not valid JSON");
        }
        if (root == null || !root.isObject()) {
            throw new ApiException(ErrorCode.MALFORMED_JSON, "Webhook body must be a JSON object");
        }
        String id = text(root, "id");
        String type = text(root, "type");
        if (id == null || id.isBlank() || type == null || type.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Webhook must contain 'id' and 'type'");
        }
        if (id.length() > MAX_ID_LENGTH) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Webhook id is too long");
        }
        JsonNode data = root.path("data");
        return new PaymentEvent(id, type, orderId(data), amount(data));
    }

    private static UUID orderId(JsonNode data) {
        String value = text(data, "order_id");
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "data.order_id is not a valid id");
        }
    }

    private static BigDecimal amount(JsonNode data) {
        JsonNode node = data.get("amount");
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.decimalValue();
        }
        try {
            return new BigDecimal(node.asText());
        } catch (NumberFormatException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "data.amount is not a number");
        }
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }
}
