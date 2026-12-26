package com.tomatolive.admin.api;

import com.tomatolive.admin.application.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN only (enforced in SecurityConfig for /api/admin/**). */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin")
public class AdminController {

    private final AdminService admin;
    private final Clock clock;

    public AdminController(AdminService admin, Clock clock) {
        this.admin = admin;
        this.clock = clock;
    }

    @GetMapping("/invariants")
    @Operation(summary = "Dispatch safety checks. Every count must be 0.")
    public Map<String, Object> invariants() {
        Map<String, Long> violations = admin.invariantViolations();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", violations.values().stream().allMatch(v -> v == 0));
        body.put("violations", violations);
        body.put("checked_at", clock.instant().toString());
        return body;
    }

    @GetMapping("/stats")
    @Operation(summary = "Queue depth, online riders, surge factor")
    public Map<String, Object> stats() {
        return admin.stats();
    }
}
