package com.expensetracker.tenant;

import com.expensetracker.entity.Role;

/** Immutable, fully validated tenant context for one request. databaseName comes only from the master registry. */
public record TenantInfo(String tenantId, String tenantName, String databaseName, String userId, Role role) {
}
