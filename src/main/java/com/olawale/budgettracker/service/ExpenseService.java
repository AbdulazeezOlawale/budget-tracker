package com.olawale.budgettracker.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.olawale.budgettracker.dto.expense.CreateExpenseRequest;
import com.olawale.budgettracker.dto.expense.ExpenseResponse;
import com.olawale.budgettracker.dto.expense.UpdateExpenseRequest;
import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.Expense;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.exception.CategoryAlreadyExistsException;
import com.olawale.budgettracker.exception.InvalidCategoryTypeException;
import com.olawale.budgettracker.exception.ResourceNotFoundException;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.ExpenseRepository;
import com.olawale.budgettracker.repository.UserRepository;
import com.olawale.budgettracker.security.AuthenticatedUserResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExpenseService {

    private final ExpenseRepository expenseRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;

    @Transactional
    public ExpenseResponse createExpense(CreateExpenseRequest request) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);

        Category category = categoryRepository.findByIdAndUser_Id(request.categoryId(), owner.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));

        Expense expense = expenseRepository.save(Expense.builder()
                .user(owner)
                .category(category)
                .amount(request.amount())
                .build());

        log.info("Expense created id={} userId={}", expense.getId(), owner.getId());
        return ExpenseResponse.from(expense);
    }

    @Transactional(readOnly = true)
    public Page<ExpenseResponse> listExpenses(Pageable pageable) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        return expenseRepository.findByUser_Id(owner.getId(), pageable)
                .map(ExpenseResponse::from);
    }

    @Transactional(readOnly = true)
    public ExpenseResponse getExpenseById(Long id) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        Expense expense = expenseRepository.findByIdAndUser_Id(id, owner.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        return ExpenseResponse.from(expense);
    }

    @Transactional
    public ExpenseResponse updateExpense(Long id, UpdateExpenseRequest request) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        Expense expense = expenseRepository.findByIdAndUser_Id(id, owner.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));

        if (request.amount().isPresent()) {
            expense.setAmount(request.amount().get());
        }
        if (request.categoryId().isPresent()) {
            Category category = categoryRepository.findByIdAndUser_Id(request.categoryId().get(), owner.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
            expense.setCategory(category);
        }

        expenseRepository.save(expense);
        return ExpenseResponse.from(expense);
    }

    @Transactional
    public void deleteExpense(Long id) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        if (!expenseRepository.existsByIdAndUser_Id(id, owner.getId())) {
            throw new ResourceNotFoundException("Expense not found");
        }
        expenseRepository.deleteById(id);
    }

}
