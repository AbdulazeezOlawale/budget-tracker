package com.olawale.budgettracker.exception;

/**
 * A valid token referenced an identity that no longer resolves to a user row
 * (e.g. the account was deleted while the token was still in circulation).
 * Mapped to 401 so the client treats it as "authenticate again" rather than
 * as a server fault. Deliberately vague — no user-count or table details.
 */
public class AuthenticatedUserNotFoundException extends RuntimeException {
    public AuthenticatedUserNotFoundException() {
        super("Authenticated user could not be resolved");
    }
}
