package com.expensetracker.dto;

import com.expensetracker.entity.Expense;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record TrashedExpenseResponse(String id, String description, BigDecimal amount, LocalDate expenseDate,
                                     Instant trashedAt, long daysRemaining) {

    public static TrashedExpenseResponse from(Expense e, long daysRemaining) {
        return new TrashedExpenseResponse(e.getId(), e.getDescription(), e.getAmount(), e.getExpenseDate(),
                e.getTrashedAt(), daysRemaining);
    }
}
