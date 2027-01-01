package com.tomatolive.common.security;

import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

/** The authenticated caller, read from the verified JWT ("sub" = user id, "role" = role). */
public record CurrentUser(UUID id, Role role) {

    public static CurrentUser from(Jwt jwt) {
        if (jwt == null) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "Authentication required");
        }
        try {
            return new CurrentUser(UUID.fromString(jwt.getSubject()), Role.valueOf(jwt.getClaimAsString("role")));
        } catch (RuntimeException e) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "Token subject or role is invalid");
        }
    }

    public boolean is(Role expected) {
        return role == expected;
    }
}
