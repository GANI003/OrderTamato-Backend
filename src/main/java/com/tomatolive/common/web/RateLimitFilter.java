package com.tomatolive.common.web;

import com.tomatolive.common.error.ErrorCode;
import com.tomatolive.common.error.ProblemWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs inside the security chain, after the JWT is read, so limits are per user.
 * Not a @Component on purpose: it must not also be registered as a plain servlet filter.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final RateLimitProperties props;
    private final ProblemWriter writer;

    public RateLimitFilter(RateLimiter limiter, RateLimitProperties props, ProblemWriter writer) {
        this.limiter = limiter;
        this.props = props;
        this.writer = writer;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !props.enabled()
                || !path.startsWith("/api/")
                || path.startsWith("/api/eval/")
                || path.equals("/api/payments/webhook");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String bucket = bucketFor(request);
        int limit = limitFor(bucket);
        if (!limiter.tryAcquire(bucket + ":" + subject(request), limit)) {
            response.setHeader("Retry-After", String.valueOf(Math.max(1, 60 / Math.max(1, limit))));
            writer.write(request, response, ErrorCode.RATE_LIMITED, "Too many requests; slow down and retry later");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String bucketFor(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean post = "POST".equals(request.getMethod());
        if (post && path.equals("/api/support/ask")) {
            return "support";
        }
        if (post && path.equals("/api/orders")) {
            return "orders";
        }
        if (post && path.matches("/api/riders/[^/]+/location")) {
            return "location";
        }
        return "default";
    }

    private int limitFor(String bucket) {
        return switch (bucket) {
            case "support" -> props.supportPerMinute();
            case "orders" -> props.ordersPerMinute();
            case "location" -> props.locationPerMinute();
            default -> props.defaultPerMinute();
        };
    }

    private static String subject(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            return jwt.getName();
        }
        return request.getRemoteAddr();
    }
}
