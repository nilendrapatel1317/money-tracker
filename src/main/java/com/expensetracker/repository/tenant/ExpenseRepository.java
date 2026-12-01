package com.expensetracker.repository.tenant;

import com.expensetracker.entity.Expense;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Bound to {@code tenantMongoTemplate}: every call runs against the database of the current,
 * validated {@link com.expensetracker.tenant.TenantContext}. Without a context it throws.
 * Listing/aggregation queries (which must hide trashed/deleted rows) live in {@link ExpenseQueryRepository}.
 */
public interface ExpenseRepository extends MongoRepository<Expense, String> {
}
