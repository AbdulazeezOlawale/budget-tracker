package com.olawale.budgettracker.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.olawale.budgettracker.entity.Category;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    // User-scoped uniqueness: a user cannot have two categories with the same
    // name and type. Excludes the given id when checking on update.
    boolean existsByUser_IdAndNameAndType(Long userId, String name, String type);

    boolean existsByUser_IdAndNameAndTypeAndIdNot(Long userId, String name, String type, Long id);

    // Owner-scoped lookup for updates and deletes
    boolean existsByIdAndUser_Id(Long id, Long userId);

    java.util.Optional<Category> findByIdAndUser_Id(Long id, Long userId);

    // List all categories for a user, optionally filtered by type (INCOME/EXPENSE)
    @Query("SELECT c FROM Category c WHERE c.user.id = :userId AND (:type IS NULL OR c.type = :type)")
    Page<Category> findByUser_Id(Long userId, String type, Pageable pageable);

    java.util.List<Category> findByUser_Id(Long userId);
}
