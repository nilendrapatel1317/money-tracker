package com.expensetracker.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SelectTenantRequest(@NotBlank(message = "Tenant is required") @Size(max = 64) String tenantId) {
}
