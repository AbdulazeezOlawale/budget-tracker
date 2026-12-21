package com.olawale.budgettracker.dto.expense;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.Optional;

public record UpdateExpenseRequest(

        @NotNull(message = "Amount is required")
        Optional<BigDecimal> amount,

        Optional<Long> categoryId

) {
}
