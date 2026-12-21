package com.olawale.budgettracker.dto.income;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.Optional;

public record UpdateIncomeRequest(

        @NotNull(message = "Amount is required")
        Optional<BigDecimal> amount,

        Optional<Long> categoryId

) {
}
