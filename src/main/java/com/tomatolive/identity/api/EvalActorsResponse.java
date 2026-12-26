package com.tomatolive.identity.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

/** Exact shape required by the brief. "admins" is an extra, only present when requested. */
public record EvalActorsResponse(
        List<RiderActor> riders,
        List<Actor> restaurants,
        List<Actor> customers,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Actor> admins) {

    public record RiderActor(UUID id, String token, int capacity) {}

    public record Actor(UUID id, String token) {}
}
