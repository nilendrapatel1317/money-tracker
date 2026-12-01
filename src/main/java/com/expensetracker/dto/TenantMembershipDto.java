package com.expensetracker.dto;

import com.expensetracker.entity.Role;
import com.expensetracker.entity.TenantStatus;

/** Deliberately has NO databaseName: physical database names are never exposed to clients. */
public record TenantMembershipDto(String tenantId, String tenantName, Role role, TenantStatus status) {
}
