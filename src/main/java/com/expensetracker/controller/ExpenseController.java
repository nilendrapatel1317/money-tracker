package com.expensetracker.controller;

import com.expensetracker.dto.ApiResponse;
import com.expensetracker.dto.ClearExpensesResponse;
import com.expensetracker.dto.ExpenseRequest;
import com.expensetracker.dto.ExpenseResponse;
import com.expensetracker.dto.ExpenseSummaryResponse;
import com.expensetracker.dto.TrashedExpenseResponse;
import com.expensetracker.entity.ExpenseType;
import com.expensetracker.service.ExpenseService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tenant-scoped. TenantFilter has already validated JWT + X-Tenant-ID + membership before any method runs. */
@RestController
@RequestMapping("/api/expenses")
public class ExpenseController {

    private final ExpenseService expenseService;

    public ExpenseController(ExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ExpenseResponse>> create(@Valid @RequestBody ExpenseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Expense created successfully", expenseService.create(request)));
    }

    @GetMapping
    public ApiResponse<List<ExpenseResponse>> list(@RequestParam(required = false) String month,
                                                  @RequestParam(defaultValue = "DAILY") ExpenseType type) {
        return ApiResponse.ok(expenseService.listForMonth(month, type));
    }

    @GetMapping("/summary")
    public ApiResponse<ExpenseSummaryResponse> summary(@RequestParam(required = false) String month,
                                                       @RequestParam(defaultValue = "DAILY") ExpenseType type) {
        return ApiResponse.ok(expenseService.summary(month, type));
    }

    @GetMapping("/{id}")
    public ApiResponse<ExpenseResponse> get(@PathVariable String id,
                                            @RequestParam(defaultValue = "DAILY") ExpenseType type) {
        return ApiResponse.ok(expenseService.get(id, type));
    }

    /** "Delete" = move to Trash (soft delete). */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> moveToTrash(@PathVariable String id,
                                         @RequestParam(defaultValue = "DAILY") ExpenseType type) {
        expenseService.moveToTrash(id, type);
        return ApiResponse.ok("Expense moved to Trash", null);
    }

    /** "Clear all" moves every expense to Trash; nothing is removed from the database. */
    @DeleteMapping
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    public ApiResponse<ClearExpensesResponse> clearAll(@RequestParam(defaultValue = "DAILY") ExpenseType type) {
        String category = type == ExpenseType.DIET ? "Diet" : "Daily";
        return ApiResponse.ok("All " + category + " expenses moved to Trash", expenseService.clearAll(type));
    }

    @GetMapping("/trash")
    public ApiResponse<List<TrashedExpenseResponse>> trash(@RequestParam(defaultValue = "DAILY") ExpenseType type) {
        return ApiResponse.ok(expenseService.listTrash(type));
    }

    @PostMapping("/{id}/restore")
    public ApiResponse<Void> restore(@PathVariable String id,
                                     @RequestParam(defaultValue = "DAILY") ExpenseType type) {
        expenseService.restore(id, type);
        return ApiResponse.ok("Expense restored", null);
    }

    /** Permanent delete from Trash (isDeleted=true; the row stays in MongoDB but is never shown again). */
    @DeleteMapping("/trash/{id}")
    public ApiResponse<Void> deleteFromTrash(@PathVariable String id,
                                             @RequestParam(defaultValue = "DAILY") ExpenseType type) {
        expenseService.deleteFromTrash(id, type);
        return ApiResponse.ok("Expense deleted permanently", null);
    }
}
