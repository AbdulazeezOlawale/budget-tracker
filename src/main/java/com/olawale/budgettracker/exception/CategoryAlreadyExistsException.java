package com.olawale.budgettracker.exception;

/**
 * A unique constraint was violated in the business layer (e.g. a category name
 * already exists for this user and type). Mapped to 409. Message names the
 * conflicting value the caller just supplied.
 */
public class CategoryAlreadyExistsException extends RuntimeException {
    public CategoryAlreadyExistsException() {
        super("Category already exists for this user and type");
    }
}
