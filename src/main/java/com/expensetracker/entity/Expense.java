package com.expensetracker.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Lives in each tenant's own database ({@code expense_tenant_*}), collection {@code expenses}.
 * There is intentionally NO tenantId field: isolation is physical (separate database), not a filter.
 * Indexes are created by the tenant provisioner, not by annotations (annotations would run against the router).
 */
@Document(collection = "expenses")
public class Expense {

    @Id
    private String id;
    private String description;
    private BigDecimal amount;
    private ExpenseType expenseType = ExpenseType.DAILY;
    private LocalDate expenseDate;
    private Instant createdAt;
    private Instant updatedAt;
    private String createdBy;
    /** Soft delete step 1: moved to Trash (hidden from lists/totals, restorable until the retention period ends). */
    @Field("isTrashed")
    private boolean trashed;
    private Instant trashedAt;
    /** Soft delete step 2: permanently removed from the user's view (manual or auto after retention). Row stays in the DB. */
    @Field("isDeleted")
    private boolean deleted;
    private Instant deletedAt;

    public Expense() {
    }

    public Expense(String description, BigDecimal amount, LocalDate expenseDate, Instant now, String createdBy) {
        this.description = description;
        this.amount = amount;
        this.expenseDate = expenseDate;
        this.createdAt = now;
        this.updatedAt = now;
        this.createdBy = createdBy;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public ExpenseType getExpenseType() { return expenseType == null ? ExpenseType.DAILY : expenseType; }
    public void setExpenseType(ExpenseType expenseType) { this.expenseType = expenseType; }
    public LocalDate getExpenseDate() { return expenseDate; }
    public void setExpenseDate(LocalDate expenseDate) { this.expenseDate = expenseDate; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public boolean isTrashed() { return trashed; }
    public void setTrashed(boolean trashed) { this.trashed = trashed; }
    public Instant getTrashedAt() { return trashedAt; }
    public void setTrashedAt(Instant trashedAt) { this.trashedAt = trashedAt; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
}
