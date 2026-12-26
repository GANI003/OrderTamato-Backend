package com.tomatolive.dispatch.infrastructure;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * used_slots = pending offers + active orders. Changed only with conditional atomic updates;
 * the CHECK (used_slots <= capacity) constraint makes over-assignment impossible even if code were wrong.
 */
@Repository
public class RiderSlotRepository {

    private final JdbcClient jdbc;

    public RiderSlotRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if a slot was reserved (rider had free capacity) */
    public boolean tryReserveSlot(UUID riderId) {
        return jdbc.sql("UPDATE riders SET used_slots = used_slots + 1 WHERE id = :id AND used_slots < capacity")
                        .param("id", riderId)
                        .update()
                == 1;
    }

    public void releaseSlot(UUID riderId) {
        jdbc.sql("UPDATE riders SET used_slots = used_slots - 1 WHERE id = :id AND used_slots > 0")
                .param("id", riderId)
                .update();
    }
}
