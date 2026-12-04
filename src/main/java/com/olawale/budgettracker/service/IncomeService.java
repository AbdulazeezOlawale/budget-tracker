package com.olawale.budgettracker.service;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.olawale.budgettracker.dto.income.CreateIncomeRequest;
import com.olawale.budgettracker.dto.income.IncomeResponse;
import com.olawale.budgettracker.entity.Income;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.exception.AuthenticatedUserNotFoundException;
import com.olawale.budgettracker.repository.IncomeRepository;
import com.olawale.budgettracker.repository.UserRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class IncomeService {

    private final IncomeRepository incomeRepository;
    private final UserRepository userRepository;

    /**
     * Ownership rule of the whole feature: the owner comes from the security
     * context (the JWT subject the filter set), never from the request body.
     * The principal is the user's database id as a string — the identifier the
     * existing JwtAuthenticationFilter establishes for every authenticated call.
     */
    @Transactional
    public IncomeResponse createIncome(CreateIncomeRequest request) {
        User owner = resolveAuthenticatedUser();

        Income income = incomeRepository.save(Income.builder()
                .user(owner)
                .amount(request.amount())
                .build()); // createdAt is assigned by the @PrePersist callback on flush

        log.info("Income created id={} userId={}", income.getId(), owner.getId());
        return IncomeResponse.from(income);
    }

    private User resolveAuthenticatedUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof String principal)) {
            // Unreachable while the security chain is intact; defensive so a
            // misconfiguration fails as auth, never as a 500 with a stack trace.
            throw new AuthenticatedUserNotFoundException();
        }

        return parsePrincipal(principal)
                .flatMap(userRepository::findById)
                .orElseThrow(AuthenticatedUserNotFoundException::new);
    }

    private static java.util.Optional<Long> parsePrincipal(String principal) {
        try {
            return java.util.Optional.of(Long.valueOf(principal));
        } catch (NumberFormatException e) {
            return java.util.Optional.empty();
        }
    }
}
