package com.olawale.budgettracker.dto.category;

import java.util.Optional;

public record UpdateCategoryRequest(

        Optional<String> name,

        Optional<String> type

) {
}
