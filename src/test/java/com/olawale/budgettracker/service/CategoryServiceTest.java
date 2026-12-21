package com.olawale.budgettracker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

import com.olawale.budgettracker.dto.category.CreateCategoryRequest;
import com.olawale.budgettracker.dto.category.CategoryResponse;
import com.olawale.budgettracker.dto.category.UpdateCategoryRequest;
import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.exception.CategoryAlreadyExistsException;
import com.olawale.budgettracker.exception.InvalidCategoryTypeException;
import com.olawale.budgettracker.exception.ResourceNotFoundException;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CategoryService categoryService;

    private User owner;

    @BeforeEach
    void authenticate() {
        owner = User.builder().id(42L).email("owner@test.com").fullName("Owner")
                .passwordHash("hash").build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("42", null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("valid creation persists name and type")
    void persistsNameAndType() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.existsByUser_IdAndNameAndType(42L, "Groceries", "EXPENSE"))
                .thenReturn(false);
        when(categoryRepository.save(any(Category.class))).thenAnswer(inv -> {
            Category category = inv.getArgument(0);
            return Category.builder().id(7L).user(category.getUser())
                    .name(category.getName()).type(category.getType())
                    .createdAt(Instant.now()).build();
        });

        CategoryResponse response = categoryService.createCategory(
                new CreateCategoryRequest("Groceries", "EXPENSE"));

        assertThat(response.name()).isEqualTo("Groceries");
        assertThat(response.type()).isEqualTo("EXPENSE");
        verify(categoryRepository).save(any(Category.class));
    }

    @Test
    @DisplayName("category is associated with the authenticated user, never a request value")
    void associatesAuthenticatedUser() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.existsByUser_IdAndNameAndType(42L, "Rent", "EXPENSE"))
                .thenReturn(false);
        when(categoryRepository.save(any(Category.class))).thenAnswer(inv -> {
            Category category = inv.getArgument(0);
            return Category.builder().id(7L).user(category.getUser())
                    .name(category.getName()).type(category.getType())
                    .createdAt(Instant.now()).build();
        });

        categoryService.createCategory(new CreateCategoryRequest("Rent", "EXPENSE"));

        verify(categoryRepository).save(org.mockito.ArgumentMatchers.argThat(
                category -> category.getUser().getId().equals(42L)));
    }

    @Test
    @DisplayName("duplicate category name for same user and type → 409")
    void rejectsDuplicateCategory() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.existsByUser_IdAndNameAndType(42L, "Groceries", "EXPENSE"))
                .thenReturn(true);

        assertThatThrownBy(() -> categoryService.createCategory(
                new CreateCategoryRequest("Groceries", "EXPENSE")))
                .isInstanceOf(CategoryAlreadyExistsException.class);
    }

    @Test
    @DisplayName("invalid category type → controlled error")
    void rejectsInvalidType() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));

        assertThatThrownBy(() -> categoryService.createCategory(
                new CreateCategoryRequest("Groceries", "INVALID")))
                .isInstanceOf(InvalidCategoryTypeException.class);
    }

    @Test
    @DisplayName("authenticated user that no longer resolves is rejected with a controlled error")
    void rejectsUnresolvableUser() {
        when(userRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> categoryService.createCategory(
                new CreateCategoryRequest("Food", "EXPENSE")))
                .isInstanceOf(AuthenticatedUserNotFoundException.class);
    }

    @Test
    @DisplayName("unauthenticated execution (no security context) fails as auth, not as a 500")
    void rejectsMissingAuthentication() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> categoryService.createCategory(
                new CreateCategoryRequest("Food", "EXPENSE")))
                .isInstanceOf(AuthenticatedUserNotFoundException.class);
    }

    @Test
    @DisplayName("update category not found for this user → 404")
    void rejectsUpdateNotFound() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.findByIdAndUser_Id(99L, 42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> categoryService.updateCategory(99L,
                new UpdateCategoryRequest(Optional.of("New Name"), Optional.empty())))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("delete category not found for this user → 404")
    void rejectsDeleteNotFound() {
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(categoryRepository.existsByIdAndUser_Id(99L, 42L)).thenReturn(false);

        assertThatThrownBy(() -> categoryService.deleteCategory(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
