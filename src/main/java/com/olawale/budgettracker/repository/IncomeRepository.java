package com.olawale.budgettracker.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.olawale.budgettracker.entity.Income;

public interface IncomeRepository extends JpaRepository<Income, Long> {

    // User-scoped counting: the primitive for any future "my incomes" retrieval.
    // Deliberately user_id-scoped so no code path ever needs to load all incomes.
    long countByUser_Id(Long userId);
}
