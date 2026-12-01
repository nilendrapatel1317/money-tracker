package com.expensetracker.dto;

import java.math.BigDecimal;

public record ExpenseSummaryResponse(String month, BigDecimal totalAmount, long totalTransactions) {
}
