package com.tomatolive.common.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Writes the standard error JSON from servlet filters (e.g. Spring Security), where no controller advice runs. */
@Component
public class ProblemWriter {

    private final ApiErrorFactory factory;
    private final ObjectMapper objectMapper;

    public ProblemWriter(ApiErrorFactory factory, ObjectMapper objectMapper) {
        this.factory = factory;
        this.objectMapper = objectMapper;
    }

    public void write(HttpServletRequest request, HttpServletResponse response, ErrorCode code, String detail)
            throws IOException {
        ApiError body = factory.build(code.status(), code.name(), detail, request.getRequestURI(), null);
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getOutputStream().write(objectMapper.writeValueAsBytes(body));
    }
}
