package com.olawale.budgettracker.dto.expense;

import java.math.BigDecimal;
import java.time.Instant;

import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.Expense;

/**
 * The only view of an expense the API exposes. The User relationship is a lazy
 * JPA association and is intentionally NOT mapped here — no hash, no token,
 * no internal columns can ever reach JSON through this type.
 */
public record ExpenseResponse(
        Long id,
        Long categoryId,
        String categoryName,
        BigDecimal amount,
        Instant createdAt
) {
    public static ExpenseResponse from(Expense expense) {
        Category category = expense.getCategory();
        return new ExpenseResponse(
                expense.getId(),
                category != null ? category.getId() : null,
                category != null ? category.getName() : null,
                expense.getAmount(),
                expense.getCreatedAt()
        );
    }
}
