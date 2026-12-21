package com.olawale.budgettracker.exception;

/**
 * A requested resource (income, expense, category, budget, ...) was not found
 * or does not belong to the authenticated user. Mapped to 404 so the client
 * cannot distinguish "does not exist" from "not yours" — no information
 * leakage about other users' resources.
 */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
