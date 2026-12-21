package com.olawale.budgettracker.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.repository.UserRepository;

import java.util.Optional;

/**
 * Resolves the authenticated user from the security context (the JWT subject the
 * filter set), shared by all user-scoped services. The principal is the user's
 * database id as a string.
 */
public final class AuthenticatedUserResolver {

    private AuthenticatedUserResolver() {
    }

    public static User resolve(UserRepository userRepository) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof String principal)) {
            throw new AuthenticatedUserNotFoundException();
        }

        return parsePrincipal(principal)
                .flatMap(userRepository::findById)
                .orElseThrow(AuthenticatedUserNotFoundException::new);
    }

    private static Optional<Long> parsePrincipal(String principal) {
        try {
            return Optional.of(Long.valueOf(principal));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
