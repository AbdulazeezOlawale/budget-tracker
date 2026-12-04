package com.olawale.budgettracker.dto.income;

import java.math.BigDecimal;
import java.time.Instant;

import com.olawale.budgettracker.entity.Income;

/**
 * The only view of an income the API exposes. The User relationship is a lazy
 * JPA association and is intentionally NOT mapped here — no hash, no token,
 * no internal columns can ever reach JSON through this type.
 */
public record IncomeResponse(
        Long id,
        BigDecimal amount,
        Instant createdAt
) {
    public static IncomeResponse from(Income income) {
        return new IncomeResponse(income.getId(), income.getAmount(), income.getCreatedAt());
    }
}
