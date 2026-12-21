package com.olawale.budgettracker.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.olawale.budgettracker.entity.Income;

public interface IncomeRepository extends JpaRepository<Income, Long> {

    // User-scoped counting: the primitive for any future "my incomes" retrieval.
    // Deliberately user_id-scoped so no code path ever needs to load all incomes.
    long countByUser_Id(Long userId);

    // Owner-enforced lookup: returns empty if the income does not exist or
    // does not belong to the user — no information leakage.
    Optional<Income> findByIdAndUser_Id(Long id, Long userId);

    boolean existsByIdAndUser_Id(Long id, Long userId);

    // Paginated list for the authenticated user, with category eager-loaded
    // to avoid N+1 on the response DTO.
    @Query("SELECT i FROM Income i LEFT JOIN FETCH i.category WHERE i.user.id = :userId")
    Page<Income> findByUser_Id(Long userId, Pageable pageable);
}
