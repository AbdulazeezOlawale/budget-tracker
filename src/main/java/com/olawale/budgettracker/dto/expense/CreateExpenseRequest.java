package com.olawale.budgettracker.dto.expense;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * The only fields a client may send: categoryId and amount. userId, createdAt
 * and ids are deliberately absent — ownership comes from the authenticated
 * principal, timestamps from the server. The column constraints (NOT NULL on
 * user_id, CHECK amount >= 1.00, FK on category_id) are enforced by the
 * database as well, so a valid request can never be truncated or rejected.
 */
public record CreateExpenseRequest(

        @NotNull(message = "Category is required")
        Long categoryId,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "1.00", inclusive = true, message = "Expense must be at least 1.00")
        @Digits(integer = 15, fraction = 2, message = "Amount supports at most 2 decimal places")
        BigDecimal amount

) {
}
