package com.tomatolive.order.domain;

import static com.tomatolive.order.domain.OrderStatus.ACCEPTED;
import static com.tomatolive.order.domain.OrderStatus.CANCELLED;
import static com.tomatolive.order.domain.OrderStatus.DELIVERED;
import static com.tomatolive.order.domain.OrderStatus.PICKED_UP;
import static com.tomatolive.order.domain.OrderStatus.PLACED;
import static com.tomatolive.order.domain.OrderStatus.READY;

import com.tomatolive.common.security.Role;

/**
 * Which role may perform which (legal) transition. Legality itself is OrderStatus.canMoveTo.
 * Ownership ("this restaurant", "the assigned rider") is checked by the application layer.
 */
public final class TransitionPolicy {

    private TransitionPolicy() {}

    public static boolean roleMayPerform(Role role, OrderStatus from, OrderStatus to) {
        return switch (role) {
            case ADMIN -> true;
            case RESTAURANT -> (from == PLACED && to == ACCEPTED)
                    || (from == ACCEPTED && to == READY)
                    || (to == CANCELLED && (from == PLACED || from == ACCEPTED));
            case RIDER -> (from == READY && to == PICKED_UP) || (from == PICKED_UP && to == DELIVERED);
            case CUSTOMER -> from == PLACED && to == CANCELLED;
        };
    }
}
