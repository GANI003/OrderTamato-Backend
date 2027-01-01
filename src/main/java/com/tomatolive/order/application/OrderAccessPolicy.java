package com.tomatolive.order.application;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.common.security.Role;
import com.tomatolive.order.domain.OrderStatus;
import com.tomatolive.order.domain.TransitionPolicy;
import com.tomatolive.order.infrastructure.OrderRow;
import org.springframework.stereotype.Component;

/** Ownership rules. Kept in one class so they are easy to read, test and explain. */
@Component
public class OrderAccessPolicy {

    public void checkCanView(CurrentUser user, OrderRow order) {
        boolean allowed = switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> order.customerId().equals(user.id());
            case RESTAURANT -> order.restaurantId().equals(user.id());
            case RIDER -> user.id().equals(order.riderId());
        };
        if (!allowed) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You cannot access this order");
        }
    }

    /**
     * Step 2 of the status flow: may this caller touch this order at all?
     * Riders pass here on purpose; their "assigned rider" check runs after the legality check,
     * so an illegal move such as PLACED -> DELIVERED is reported as 409 for every role.
     */
    public void checkCanRequestStatusChange(CurrentUser user, OrderRow order) {
        boolean allowed = switch (user.role()) {
            case ADMIN, RIDER -> true;
            case CUSTOMER -> order.customerId().equals(user.id());
            case RESTAURANT -> order.restaurantId().equals(user.id());
        };
        if (!allowed) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You cannot change this order");
        }
    }

    /** Step 4: may this caller perform this specific (already legal) transition? */
    public void checkMayPerform(CurrentUser user, OrderRow order, OrderStatus target) {
        if (!TransitionPolicy.roleMayPerform(user.role(), order.status(), target)) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Role " + user.role() + " cannot move an order from " + order.status() + " to " + target);
        }
        if (user.is(Role.RIDER) && !user.id().equals(order.riderId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only the assigned rider can update this order");
        }
    }
}
