package com.technoboost.common;

import com.technoboost.security.UserPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** Static access to the authenticated user of the current request. */
public final class CurrentUser {

    public static final String SYSTEM = "system";

    private CurrentUser() {
    }

    public static Optional<UserPrincipal> principal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal p) {
            return Optional.of(p);
        }
        return Optional.empty();
    }

    public static Long id() {
        return principal().map(UserPrincipal::getId).orElse(null);
    }

    public static String email() {
        return principal().map(UserPrincipal::getEmail).orElse(SYSTEM);
    }

    public static String displayName() {
        return principal().map(p -> p.getFirstName() + " " + p.getLastName() + " <" + p.getEmail() + ">")
                .orElse(SYSTEM);
    }

    public static boolean hasRole(String role) {
        return principal().map(p -> p.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .anyMatch(a -> a.equals(role)))
                .orElse(false);
    }

    public static boolean isAdmin() {
        return hasRole("ROLE_ADMIN");
    }
}
