package com.olawale.budgettracker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import com.olawale.budgettracker.dto.expense.CreateExpenseRequest;
import com.olawale.budgettracker.dto.expense.ExpenseResponse;
import com.olawale.budgettracker.dto.expense.UpdateExpenseRequest;
import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.Expense;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.exception.ResourceNotFoundException;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.ExpenseRepository;
import com.olawale.budgettracker.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class ExpenseServiceTest {

    @Mock
    private ExpenseRepository expenseRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private ExpenseService expenseService;

    private User owner;
    private Category category;

    @BeforeEach
    void authenticate() {
        owner = User.builder().id(42L).email("owner@test.com").fullName("Owner")
                .passwordHash("hash").build();
        category = Category.builder().id(7L).user(owner).name("Groceries").type("EXPENSE")
                .createdAt(Instant.now()).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("42", null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("valid creation persists category and amount")
    void persistsCategoryAndAmount() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.findByIdAndUser_Id(7L, 42L)).thenReturn(Optional.of(category));
        when(expenseRepository.save(any(Expense.class))).thenAnswer(inv -> {
            Expense expense = inv.getArgument(0);
            return Expense.builder().id(8L).user(expense.getUser())
                    .category(expense.getCategory()).amount(expense.getAmount())
                    .createdAt(Instant.now()).build();
        });

        ExpenseResponse response = expenseService.createExpense(
                new CreateExpenseRequest(7L, new BigDecimal("5000.00")));

        assertThat(response.categoryId()).isEqualTo(7L);
        assertThat(response.amount()).isEqualByComparingTo("5000.00");
        verify(expenseRepository).save(any(Expense.class));
    }

    @Test
    @DisplayName("expense is associated with the authenticated user, never a request value")
    void associatesAuthenticatedUser() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.findByIdAndUser_Id(7L, 42L)).thenReturn(Optional.of(category));
        when(expenseRepository.save(any(Expense.class))).thenAnswer(inv -> {
            Expense expense = inv.getArgument(0);
            return Expense.builder().id(8L).user(expense.getUser())
                    .category(expense.getCategory()).amount(expense.getAmount())
                    .createdAt(Instant.now()).build();
        });

        expenseService.createExpense(new CreateExpenseRequest(7L, new BigDecimal("1200.00")));

        verify(expenseRepository).save(org.mockito.ArgumentMatchers.argThat(
                expense -> expense.getUser().getId().equals(42L)));
    }

    @Test
    @DisplayName("response DTO exposes only id, categoryId, categoryName, amount, createdAt")
    void mapsOnlyPublicFields() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.findByIdAndUser_Id(7L, 42L)).thenReturn(Optional.of(category));
        Instant createdAt = Instant.parse("2026-12-01T22:00:00Z");
        when(expenseRepository.save(any(Expense.class)))
                .thenReturn(Expense.builder().id(8L).user(owner)
                        .category(category).amount(new BigDecimal("45.00"))
                        .createdAt(createdAt).build());

        ExpenseResponse response = expenseService.createExpense(
                new CreateExpenseRequest(7L, new BigDecimal("45.00")));

        assertThat(response.id()).isEqualTo(8L);
        assertThat(response.categoryId()).isEqualTo(7L);
        assertThat(response.categoryName()).isEqualTo("Groceries");
        assertThat(response.amount()).isEqualByComparingTo("45.00");
        assertThat(response.createdAt()).isEqualTo(createdAt);
    }

    @Test
    @DisplayName("nonexistent category for this user → 404")
    void rejectsNonexistentCategory() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.findByIdAndUser_Id(99L, 42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> expenseService.createExpense(
                new CreateExpenseRequest(99L, new BigDecimal("10.00"))))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("category belonging to another user → 404")
    void rejectsOtherUsersCategory() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.findByIdAndUser_Id(99L, 42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> expenseService.createExpense(
                new CreateExpenseRequest(99L, new BigDecimal("10.00"))))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("authenticated user that no longer resolves is rejected with a controlled error")
    void rejectsUnresolvableUser() {
        when(userRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> expenseService.createExpense(
                new CreateExpenseRequest(7L, new BigDecimal("10.00"))))
                .isInstanceOf(AuthenticatedUserNotFoundException.class);
    }

    @Test
    @DisplayName("unauthenticated execution (no security context) fails as auth, not as a 500")
    void rejectsMissingAuthentication() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> expenseService.createExpense(
                new CreateExpenseRequest(7L, new BigDecimal("10.00"))))
                .isInstanceOf(AuthenticatedUserNotFoundException.class);
    }

    @Test
    @DisplayName("update expense not found for this user → 404")
    void rejectsUpdateNotFound() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(expenseRepository.findByIdAndUser_Id(99L, 42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> expenseService.updateExpense(99L,
                new UpdateExpenseRequest(Optional.of(new BigDecimal("20.00")), Optional.empty())))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("delete expense not found for this user → 404")
    void rejectsDeleteNotFound() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(expenseRepository.existsByIdAndUser_Id(99L, 42L)).thenReturn(false);

        assertThatThrownBy(() -> expenseService.deleteExpense(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
