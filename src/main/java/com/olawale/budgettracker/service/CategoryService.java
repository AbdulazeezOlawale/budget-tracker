package com.olawale.budgettracker.service;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.olawale.budgettracker.dto.category.CategoryResponse;
import com.olawale.budgettracker.dto.category.CreateCategoryRequest;
import com.olawale.budgettracker.dto.category.UpdateCategoryRequest;
import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.exception.CategoryAlreadyExistsException;
import com.olawale.budgettracker.exception.InvalidCategoryTypeException;
import com.olawale.budgettracker.exception.ResourceNotFoundException;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.UserRepository;
import com.olawale.budgettracker.security.AuthenticatedUserResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;

    @Transactional
    public CategoryResponse createCategory(CreateCategoryRequest request) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        validateType(request.type());

        if (categoryRepository.existsByUser_IdAndNameAndType(owner.getId(), request.name(), request.type())) {
            throw new CategoryAlreadyExistsException();
        }

        Category category = categoryRepository.save(Category.builder()
                .user(owner)
                .name(request.name())
                .type(request.type())
                .build());

        log.info("Category created id={} userId={} name={} type={}",
                category.getId(), owner.getId(), category.getName(), category.getType());
        return CategoryResponse.from(category);
    }

    @Transactional(readOnly = true)
    public Page<CategoryResponse> listCategories(String type, Pageable pageable) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        return categoryRepository.findByUser_Id(owner.getId(), type, pageable)
                .map(CategoryResponse::from);
    }

    @Transactional(readOnly = true)
    public CategoryResponse getCategoryById(Long id) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        Category category = categoryRepository.findByIdAndUser_Id(id, owner.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
        return CategoryResponse.from(category);
    }

    @Transactional
    public CategoryResponse updateCategory(Long id, UpdateCategoryRequest request) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        Category category = categoryRepository.findByIdAndUser_Id(id, owner.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));

        String newName = request.name().filter(name -> !name.isBlank())
                .orElse(category.getName());
        String newType = request.type().filter(type -> !type.isBlank())
                .orElse(category.getType());
        validateType(newType);

        if (!newName.equals(category.getName()) || !newType.equals(category.getType())) {
            if (categoryRepository.existsByUser_IdAndNameAndTypeAndIdNot(
                    owner.getId(), newName, newType, id)) {
                throw new CategoryAlreadyExistsException();
            }
            category.setName(newName);
            category.setType(newType);
        }

        categoryRepository.save(category);
        return CategoryResponse.from(category);
    }

    @Transactional
    public void deleteCategory(Long id) {
        User owner = AuthenticatedUserResolver.resolve(userRepository);
        if (!categoryRepository.existsByIdAndUser_Id(id, owner.getId())) {
            throw new ResourceNotFoundException("Category not found");
        }
        categoryRepository.deleteById(id);
    }

    private void validateType(String type) {
        if (!"INCOME".equals(type) && !"EXPENSE".equals(type)) {
            throw new InvalidCategoryTypeException();
        }
    }

}
