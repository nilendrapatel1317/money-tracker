package com.expensetracker.dto;

import com.expensetracker.entity.Expense;
import com.expensetracker.entity.ExpenseType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record ExpenseResponse(String id, String description, BigDecimal amount, LocalDate expenseDate,
                              Instant createdAt, String createdBy, ExpenseType expenseType) {

    public static ExpenseResponse from(Expense e) {
        return new ExpenseResponse(e.getId(), e.getDescription(), e.getAmount(), e.getExpenseDate(),
                e.getCreatedAt(), e.getCreatedBy(), e.getExpenseType());
    }
}
