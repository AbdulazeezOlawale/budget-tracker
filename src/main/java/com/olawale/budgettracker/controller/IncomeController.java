package com.olawale.budgettracker.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.olawale.budgettracker.dto.income.CreateIncomeRequest;
import com.olawale.budgettracker.dto.income.IncomeResponse;
import com.olawale.budgettracker.service.IncomeService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/incomes")
@RequiredArgsConstructor
public class IncomeController {

    private final IncomeService incomeService;

    /**
     * The body carries ONLY the amount. Owner identity arrives via the
     * Authorization header's JWT and is resolved inside the service.
     */
    @PostMapping
    public ResponseEntity<IncomeResponse> createIncome(@Valid @RequestBody CreateIncomeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(incomeService.createIncome(request));
    }
}
