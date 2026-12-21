package com.olawale.budgettracker.exception;

/**
 * A request supplied an invalid category type (not INCOME or EXPENSE).
 * Mapped to 400 by the validation handler.
 */
public class InvalidCategoryTypeException extends RuntimeException {
    public InvalidCategoryTypeException() {
        super("Category type must be INCOME or EXPENSE");
    }
}
