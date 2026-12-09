package com.expensetracker.dto;

import com.expensetracker.entity.ExpenseType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Note: no date field. Any client-supplied expenseDate is ignored; the backend assigns today's date. */
public record ExpenseRequest(
        @NotBlank(message = "Description is required") @Size(max = 200, message = "Description must be at most 200 characters") String description,
        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be at least 0.01")
        @DecimalMax(value = "9999999999.99", message = "Amount is too large")
        @Digits(integer = 10, fraction = 2, message = "Amount may have at most 2 decimal places") BigDecimal amount,
        ExpenseType expenseType) {
}
