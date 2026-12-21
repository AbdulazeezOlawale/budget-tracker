package com.olawale.budgettracker.dto.category;

import java.time.Instant;

import com.olawale.budgettracker.entity.Category;

public record CategoryResponse(
        Long id,
        String name,
        String type,
        Instant createdAt
) {
    public static CategoryResponse from(Category category) {
        return new CategoryResponse(
                category.getId(),
                category.getName(),
                category.getType(),
                category.getCreatedAt()
        );
    }
}
