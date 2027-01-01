package com.tomatolive.support.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.dispatch.application.DispatchStateQuery;
import com.tomatolive.identity.application.DirectoryService;
import com.tomatolive.location.application.LocationStore;
import com.tomatolive.order.application.OrderQueryService;
import com.tomatolive.tracking.application.EtaProperties;
import com.tomatolive.tracking.application.EtaService;
import java.time.Clock;
import org.springframework.stereotype.Component;

@Component
public class SupportToolsFactory {

    private final OrderQueryService orders;
    private final DispatchStateQuery dispatchState;
    private final LocationStore locations;
    private final DirectoryService directory;
    private final EtaService eta;
    private final EtaProperties etaProperties;
    private final Clock clock;
    private final ObjectMapper plainJson = new ObjectMapper(); // tool payloads use explicit snake_case keys

    public SupportToolsFactory(
            OrderQueryService orders,
            DispatchStateQuery dispatchState,
            LocationStore locations,
            DirectoryService directory,
            EtaService eta,
            EtaProperties etaProperties,
            Clock clock) {
        this.orders = orders;
        this.dispatchState = dispatchState;
        this.locations = locations;
        this.directory = directory;
        this.eta = eta;
        this.etaProperties = etaProperties;
        this.clock = clock;
    }

    public SupportTools forUser(CurrentUser user) {
        return new SupportTools(
                user, orders, dispatchState, locations, directory, eta, etaProperties.defaultPrep(), clock, plainJson);
    }
}
