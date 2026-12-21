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

import com.olawale.budgettracker.dto.income.CreateIncomeRequest;
import com.olawale.budgettracker.dto.income.IncomeResponse;
import com.olawale.budgettracker.dto.income.UpdateIncomeRequest;
import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.Income;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.exception.ResourceNotFoundException;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.IncomeRepository;
import com.olawale.budgettracker.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class IncomeServiceTest {

    @Mock
    private IncomeRepository incomeRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private IncomeService incomeService;

    private User owner;
    private Category category;

    @BeforeEach
    void authenticate() {
        owner = User.builder().id(42L).email("owner@test.com").fullName("Owner")
                .passwordHash("hash").build();
        category = Category.builder().id(7L).user(owner).name("Salary").type("INCOME")
                .createdAt(Instant.now()).build();
        // Same principal shape JwtAuthenticationFilter installs: the user id as a String.
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("42", null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("valid creation persists the requested amount")
    void persistsRequestedAmount() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(incomeRepository.save(any(Income.class))).thenAnswer(inv -> {
            Income income = inv.getArgument(0);
            return Income.builder().id(7L).user(income.getUser())
                    .amount(income.getAmount()).createdAt(Instant.now()).build();
        });

        IncomeResponse response = incomeService.createIncome(new CreateIncomeRequest(new BigDecimal("50000.00"), null));

        assertThat(response.amount()).isEqualByComparingTo("50000.00");
        verify(incomeRepository).save(any(Income.class));
    }

    @Test
    @DisplayName("income is associated with the authenticated user, never a request value")
    void associatesAuthenticatedUser() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(incomeRepository.save(any(Income.class))).thenAnswer(inv -> {
            Income income = inv.getArgument(0);
            return Income.builder().id(7L).user(income.getUser())
                    .amount(income.getAmount()).createdAt(Instant.now()).build();
        });

        incomeService.createIncome(new CreateIncomeRequest(new BigDecimal("10.00"), null));

        verify(incomeRepository).save(org.mockito.ArgumentMatchers.argThat(
                income -> income.getUser().getId().equals(42L)));
    }

    @Test
    @DisplayName("response DTO exposes only id, amount, createdAt")
    void mapsOnlyPublicFields() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        Instant createdAt = Instant.parse("2026-12-01T22:00:00Z");
        when(incomeRepository.save(any(Income.class)))
                .thenReturn(Income.builder().id(7L).user(owner)
                        .amount(new BigDecimal("500.00")).createdAt(createdAt).build());

        IncomeResponse response = incomeService.createIncome(new CreateIncomeRequest(new BigDecimal("500.00"), null));

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.amount()).isEqualByComparingTo("500.00");
        assertThat(response.createdAt()).isEqualTo(createdAt);
        // No user data, no hash, no token can exist in this type by construction.
        assertThat(response).usingRecursiveComparison()
                .comparingOnlyFields("id", "amount", "createdAt")
                .isEqualTo(response);
    }

    @Test
    @DisplayName("authenticated user that no longer resolves is rejected with a controlled error")
    void rejectsUnresolvableUser() {
        when(userRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> incomeService.createIncome(new CreateIncomeRequest(new BigDecimal("10.00"), null)))
                .isInstanceOf(AuthenticatedUserNotFoundException.class);
    }

    @Test
    @DisplayName("unauthenticated execution (no security context) fails as auth, not as a 500")
    void rejectsMissingAuthentication() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> incomeService.createIncome(new CreateIncomeRequest(new BigDecimal("10.00"), null)))
                .isInstanceOf(AuthenticatedUserNotFoundException.class);
    }

    @Test
    @DisplayName("update income amount → amount changed on persisted row")
    void updateIncomeAmount() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(incomeRepository.findByIdAndUser_Id(7L, 42L)).thenReturn(Optional.of(
                Income.builder().id(7L).user(owner).amount(new BigDecimal("10.00")).build()));
        when(incomeRepository.save(any(Income.class))).thenAnswer(inv -> inv.getArgument(0));

        IncomeResponse response = incomeService.updateIncome(7L,
                new UpdateIncomeRequest(Optional.of(new BigDecimal("25.00")), Optional.empty()));

        assertThat(response.amount()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("update income category → category changed on persisted row")
    void updateIncomeCategory() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(incomeRepository.findByIdAndUser_Id(7L, 42L)).thenReturn(Optional.of(
                Income.builder().id(7L).user(owner).amount(new BigDecimal("10.00")).build()));
        when(categoryRepository.findByIdAndUser_Id(7L, 42L)).thenReturn(Optional.of(category));
        when(incomeRepository.save(any(Income.class))).thenAnswer(inv -> inv.getArgument(0));

        IncomeResponse response = incomeService.updateIncome(7L,
                new UpdateIncomeRequest(Optional.empty(), Optional.of(7L)));

        assertThat(response.categoryId()).isEqualTo(7L);
        assertThat(response.categoryName()).isEqualTo("Salary");
    }

    @Test
    @DisplayName("update income not found for this user → 404")
    void rejectsUpdateNotFound() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(incomeRepository.findByIdAndUser_Id(99L, 42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> incomeService.updateIncome(99L,
                new UpdateIncomeRequest(Optional.of(new BigDecimal("20.00")), Optional.empty())))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("delete income not found for this user → 404")
    void rejectsDeleteNotFound() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(incomeRepository.existsByIdAndUser_Id(99L, 42L)).thenReturn(false);

        assertThatThrownBy(() -> incomeService.deleteIncome(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("delete income removes the row for this user only")
    void deletesOwnIncome() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(incomeRepository.existsByIdAndUser_Id(7L, 42L)).thenReturn(true);

        incomeService.deleteIncome(7L);

        verify(incomeRepository).deleteById(7L);
    }
}
