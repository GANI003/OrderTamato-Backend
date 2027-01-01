package com.tomatolive.order;

import static com.tomatolive.common.security.Role.ADMIN;
import static com.tomatolive.common.security.Role.CUSTOMER;
import static com.tomatolive.common.security.Role.RESTAURANT;
import static com.tomatolive.common.security.Role.RIDER;
import static com.tomatolive.order.domain.OrderStatus.ACCEPTED;
import static com.tomatolive.order.domain.OrderStatus.CANCELLED;
import static com.tomatolive.order.domain.OrderStatus.DELIVERED;
import static com.tomatolive.order.domain.OrderStatus.PICKED_UP;
import static com.tomatolive.order.domain.OrderStatus.PLACED;
import static com.tomatolive.order.domain.OrderStatus.READY;
import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.order.domain.TransitionPolicy;
import org.junit.jupiter.api.Test;

class TransitionPolicyTest {

    @Test
    void restaurantRunsTheKitchenSteps() {
        assertThat(TransitionPolicy.roleMayPerform(RESTAURANT, PLACED, ACCEPTED)).isTrue();
        assertThat(TransitionPolicy.roleMayPerform(RESTAURANT, ACCEPTED, READY)).isTrue();
        assertThat(TransitionPolicy.roleMayPerform(RESTAURANT, READY, PICKED_UP)).isFalse();
    }

    @Test
    void riderRunsTheDeliverySteps() {
        assertThat(TransitionPolicy.roleMayPerform(RIDER, READY, PICKED_UP)).isTrue();
        assertThat(TransitionPolicy.roleMayPerform(RIDER, PICKED_UP, DELIVERED)).isTrue();
        assertThat(TransitionPolicy.roleMayPerform(RIDER, ACCEPTED, READY)).isFalse();
        assertThat(TransitionPolicy.roleMayPerform(RIDER, READY, CANCELLED)).isFalse();
    }

    @Test
    void cancellationRules() {
        assertThat(TransitionPolicy.roleMayPerform(CUSTOMER, PLACED, CANCELLED)).isTrue();
        assertThat(TransitionPolicy.roleMayPerform(CUSTOMER, ACCEPTED, CANCELLED)).isFalse();
        assertThat(TransitionPolicy.roleMayPerform(RESTAURANT, PLACED, CANCELLED)).isTrue();
        assertThat(TransitionPolicy.roleMayPerform(RESTAURANT, ACCEPTED, CANCELLED)).isTrue();
        assertThat(TransitionPolicy.roleMayPerform(RESTAURANT, READY, CANCELLED)).isFalse();
        assertThat(TransitionPolicy.roleMayPerform(ADMIN, READY, CANCELLED)).isTrue();
    }
}
