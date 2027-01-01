package com.tomatolive.identity.api;

import com.tomatolive.identity.application.EvalActorsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test hook. Exists only when app.eval.enabled=true (env EVAL_ENABLED); otherwise the route is a 404. */
@RestController
@RequestMapping("/api/eval")
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
@Tag(name = "Evaluation hooks")
public class EvalActorsController {

    private final EvalActorsService service;

    public EvalActorsController(EvalActorsService service) {
        this.service = service;
    }

    @PostMapping("/actors")
    @SecurityRequirements
    @Operation(summary = "Create riders, restaurants and customers with ready-to-use tokens")
    public EvalActorsResponse create(@Valid @RequestBody EvalActorsRequest request) {
        return service.create(request);
    }
}
