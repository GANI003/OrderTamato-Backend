package com.tomatolive.tracking.api;

import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.tracking.application.TrackingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@Tag(name = "Tracking")
public class TrackingController {

    private final TrackingService tracking;

    public TrackingController(TrackingService tracking) {
        this.tracking = tracking;
    }

    @GetMapping(path = "/api/orders/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Server-Sent Events: snapshot, status, rider_assigned, location and eta messages. "
            + "Token via Authorization header or ?access_token=")
    public SseEmitter track(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, HttpServletResponse response) {
        response.setHeader("X-Accel-Buffering", "no"); // tell proxies not to buffer the stream
        response.setHeader("Cache-Control", "no-cache");
        return tracking.subscribe(CurrentUser.from(jwt), id);
    }
}
