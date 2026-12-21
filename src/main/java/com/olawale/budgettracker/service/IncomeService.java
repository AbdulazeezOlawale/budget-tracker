package com.olawale.budgettracker.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.olawale.budgettracker.dto.income.CreateIncomeRequest;
import com.olawale.budgettracker.dto.income.IncomeResponse;
import com.olawale.budgettracker.dto.income.UpdateIncomeRequest;
import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.Income;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.exception.CategoryAlreadyExistsException;
import com.olawale.budgettracker.exception.InvalidCategoryTypeException;
import com.olawale.budgettracker.exception.ResourceNotFoundException;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.IncomeRepository;
import com.olawale.budgettracker.repository.UserRepository;
import com.olawale.budgettracker.security.AuthenticatedUserResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class IncomeService {

    private final IncomeRepository incomeRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;

    @Transactional
    public IncomeResponse createIncome(CreateIncomeRequest request) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);

        Category category = null;
        if (request.categoryId() != null) {
            category = categoryRepository.findByIdAndUser_Id(request.categoryId(), owner.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
        }

        Income income = incomeRepository.save(Income.builder()
                .user(owner)
                .category(category)
                .amount(request.amount())
                .build());

        log.info("Income created id={} userId={}", income.getId(), owner.getId());
        return IncomeResponse.from(income);
    }

    @Transactional(readOnly = true)
    public Page<IncomeResponse> listIncomes(Pageable pageable) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        return incomeRepository.findByUser_Id(owner.getId(), pageable)
                .map(IncomeResponse::from);
    }

    @Transactional(readOnly = true)
    public IncomeResponse getIncomeById(Long id) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        Income income = incomeRepository.findByIdAndUser_Id(id, owner.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Income not found"));
        return IncomeResponse.from(income);
    }

    @Transactional
    public IncomeResponse updateIncome(Long id, UpdateIncomeRequest request) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        Income income = incomeRepository.findByIdAndUser_Id(id, owner.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Income not found"));

        if (request.amount().isPresent()) {
            income.setAmount(request.amount().get());
        }
        if (request.categoryId().isPresent()) {
            Category category = categoryRepository.findByIdAndUser_Id(request.categoryId().get(), owner.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
            income.setCategory(category);
        }

        incomeRepository.save(income);
        return IncomeResponse.from(income);
    }

    @Transactional
    public void deleteIncome(Long id) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        if (!incomeRepository.existsByIdAndUser_Id(id, owner.getId())) {
            throw new ResourceNotFoundException("Income not found");
        }
        incomeRepository.deleteById(id);
    }
}
