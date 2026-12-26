package com.tomatolive.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.order.domain.OrderStatus;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OrderStatusTest {

    private static final Set<String> LEGAL = Set.of(
            "PLACED>ACCEPTED", "ACCEPTED>READY", "READY>PICKED_UP", "PICKED_UP>DELIVERED",
            "PLACED>CANCELLED", "ACCEPTED>CANCELLED", "READY>CANCELLED");

    @ParameterizedTest
    @CsvSource({
        "PLACED,ACCEPTED", "ACCEPTED,READY", "READY,PICKED_UP", "PICKED_UP,DELIVERED",
        "PLACED,CANCELLED", "ACCEPTED,CANCELLED", "READY,CANCELLED"
    })
    void legalTransitions(OrderStatus from, OrderStatus to) {
        assertThat(from.canMoveTo(to)).isTrue();
    }

    @Test
    void everyOtherPairIsIllegal() {
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                boolean expected = LEGAL.contains(from + ">" + to);
                assertThat(from.canMoveTo(to)).as("%s -> %s", from, to).isEqualTo(expected);
            }
        }
    }

    @Test
    void deliveredAndCancelledAreTerminal() {
        assertThat(OrderStatus.DELIVERED.isTerminal()).isTrue();
        assertThat(OrderStatus.CANCELLED.isTerminal()).isTrue();
        assertThat(OrderStatus.READY.isTerminal()).isFalse();
    }

    @Test
    void parseIsCaseInsensitive_andRejectsUnknownValues() {
        assertThat(OrderStatus.parse(" ready ")).contains(OrderStatus.READY);
        assertThat(OrderStatus.parse("FLYING")).isEmpty();
        assertThat(OrderStatus.parse(null)).isEmpty();
    }
}
