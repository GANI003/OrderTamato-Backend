package com.tomatolive.support.api;

import com.tomatolive.common.security.CurrentUser;
import com.tomatolive.support.application.SupportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Support")
public class SupportController {

    private final SupportService support;

    public SupportController(SupportService support) {
        this.support = support;
    }

    @PostMapping("/api/support/ask")
    @Operation(summary = "AI support grounded in real order data (tool calls + deterministic delay classification)")
    public SupportResponse ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SupportRequest request) {
        return support.ask(CurrentUser.from(jwt), request);
    }
}
