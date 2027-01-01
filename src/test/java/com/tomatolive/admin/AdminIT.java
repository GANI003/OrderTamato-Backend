package com.tomatolive.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.AbstractIntegrationTest;
import com.tomatolive.support.TestActors.Actors;
import com.tomatolive.support.TestApi;
import org.junit.jupiter.api.Test;

class AdminIT extends AbstractIntegrationTest {

    @Test
    void invariantsAreZero_andOnlyAdminsCanSeeThem() {
        Actors a = actors.create(0, 0, 1, 1, 2);

        TestApi.Response r = api.get("/api/admin/invariants", a.admin(0).token());

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("ok").asBoolean()).isTrue();
        assertThat(r.body().get("violations").has("double_assignment")).isTrue();
        assertThat(api.get("/api/admin/invariants", a.customer(0).token()).status()).isEqualTo(403);
    }

    @Test
    void statsAreAvailable() {
        Actors a = actors.create(0, 0, 0, 1, 2);
        TestApi.Response r = api.get("/api/admin/stats", a.admin(0).token());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().has("surge_factor")).isTrue();
    }
}
