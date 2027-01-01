package com.tomatolive.dispatch.application;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.dispatch.infrastructure.OfferRepository;
import com.tomatolive.location.application.LocationStore;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only dispatch facts for the AI support tools. */
@Service
@Transactional(readOnly = true)
public class DispatchStateQuery {

    private final OfferRepository offers;
    private final LocationStore locations;
    private final DispatchProperties props;

    public DispatchStateQuery(OfferRepository offers, LocationStore locations, DispatchProperties props) {
        this.offers = offers;
        this.locations = locations;
        this.props = props;
    }

    public DispatchState stateFor(UUID orderId, GeoPoint restaurant) {
        int nearby = restaurant == null
                ? 0
                : locations.findNearbyOnline(restaurant, props.radiusKm(), 100).size();
        return new DispatchState(offers.hasPendingForOrder(orderId), offers.countExpiredForOrder(orderId), nearby);
    }
}
