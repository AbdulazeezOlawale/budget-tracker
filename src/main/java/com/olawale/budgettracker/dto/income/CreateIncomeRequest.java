package com.olawale.budgettracker.dto.income;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * The ONLY field a client may send. userId, createdAt and ids are deliberately
 * absent — ownership comes from the authenticated principal, timestamps from
 * the server. Note the ceiling: 15 integer digits + 2 fraction digits fits
 * exactly inside the NUMERIC(17,2) column, so a valid request can never be
 * truncated or rejected by the database.
 */
public record CreateIncomeRequest(

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "1.00", inclusive = true, message = "Income must be at least 1.00")
        @Digits(integer = 15, fraction = 2, message = "Amount supports at most 2 decimal places")
        BigDecimal amount,

        Long categoryId // optional — income may be uncategorized

) {
}
