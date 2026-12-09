package com.expensetracker.service;

import com.expensetracker.dto.ClearExpensesResponse;
import com.expensetracker.dto.ExpenseRequest;
import com.expensetracker.dto.ExpenseResponse;
import com.expensetracker.dto.ExpenseSummaryResponse;
import com.expensetracker.dto.TrashedExpenseResponse;
import com.expensetracker.entity.Expense;
import com.expensetracker.entity.ExpenseType;
import com.expensetracker.entity.Role;
import com.expensetracker.exception.ApiException;
import com.expensetracker.repository.tenant.ExpenseQueryRepository;
import com.expensetracker.repository.tenant.ExpenseRepository;
import com.expensetracker.tenant.TenantContext;
import com.expensetracker.tenant.TenantInfo;
import com.expensetracker.util.MonthParser;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * All methods operate on the CURRENT tenant's database (chosen by the validated TenantContext).
 * Expenses are NEVER removed from MongoDB: "delete" = move to Trash (isTrashed), "delete from Trash"
 * or 30-day expiry = isDeleted. Only non-trashed, non-deleted rows are listed or counted.
 */
@Service
public class ExpenseService {

    public static final int TRASH_RETENTION_DAYS = 30;
    private static final Logger log = LoggerFactory.getLogger(ExpenseService.class);

    private final ExpenseRepository expenseRepository;
    private final ExpenseQueryRepository queryRepository;
    private final Clock clock;

    public ExpenseService(ExpenseRepository expenseRepository, ExpenseQueryRepository queryRepository, Clock clock) {
        this.expenseRepository = expenseRepository;
        this.queryRepository = queryRepository;
        this.clock = clock;
    }

    public ExpenseResponse create(ExpenseRequest request) {
        TenantInfo tenant = TenantContext.require();
        Instant now = clock.instant();
        // The date is ALWAYS today in the app time zone, regardless of which month the user is viewing.
        Expense expense = new Expense(request.description().trim(),
                request.amount().setScale(2, RoundingMode.UNNECESSARY), LocalDate.now(clock), now, tenant.userId());
        expense.setExpenseType(request.expenseType() == null ? ExpenseType.DAILY : request.expenseType());
        Expense saved = expenseRepository.save(expense);
        log.info("Expense created tenant={} id={}", tenant.tenantId(), saved.getId());
        return ExpenseResponse.from(saved);
    }

    public List<ExpenseResponse> listForMonth(String month, ExpenseType type) {
        YearMonth ym = MonthParser.parseOrCurrent(month, clock);
        return queryRepository.findActiveInRange(ym.atDay(1), ym.plusMonths(1).atDay(1), type)
                .stream().map(ExpenseResponse::from).toList();
    }

    public ExpenseSummaryResponse summary(String month, ExpenseType type) {
        YearMonth ym = MonthParser.parseOrCurrent(month, clock);
        var totals = queryRepository.totalsBetween(ym.atDay(1), ym.plusMonths(1).atDay(1), type);
        return new ExpenseSummaryResponse(ym.toString(), totals.total(), totals.count());
    }

    public ExpenseResponse get(String id, ExpenseType type) {
        return ExpenseResponse.from(findActive(id, type));
    }

    /** "Delete": move to Trash. */
    public void moveToTrash(String id, ExpenseType type) {
        TenantInfo tenant = TenantContext.require();
        Expense expense = findActive(id, type);
        requireOwnerOrAdmin(tenant, expense);
        Instant now = clock.instant();
        expense.setTrashed(true);
        expense.setTrashedAt(now);
        expense.setUpdatedAt(now);
        expenseRepository.save(expense);
        log.info("Expense trashed tenant={} id={}", tenant.tenantId(), id);
    }

    public List<TrashedExpenseResponse> listTrash(ExpenseType type) {
        Instant now = clock.instant();
        return queryRepository.findTrashed(now.minus(Duration.ofDays(TRASH_RETENTION_DAYS)), type).stream()
                .map(e -> TrashedExpenseResponse.from(e, daysRemaining(e, now))).toList();
    }

    public void restore(String id, ExpenseType type) {
        TenantInfo tenant = TenantContext.require();
        Expense expense = findInTrash(id, type);
        requireOwnerOrAdmin(tenant, expense);
        expense.setTrashed(false);
        expense.setTrashedAt(null);
        expense.setUpdatedAt(clock.instant());
        expenseRepository.save(expense);
        log.info("Expense restored tenant={} id={}", tenant.tenantId(), id);
    }

    /** Manual delete from Trash: isDeleted=true. The document stays in MongoDB but is invisible to the user. */
    public void deleteFromTrash(String id, ExpenseType type) {
        TenantInfo tenant = TenantContext.require();
        Expense expense = findInTrash(id, type);
        requireOwnerOrAdmin(tenant, expense);
        Instant now = clock.instant();
        expense.setDeleted(true);
        expense.setDeletedAt(now);
        expense.setUpdatedAt(now);
        expenseRepository.save(expense);
        log.info("Expense deleted from trash tenant={} id={}", tenant.tenantId(), id);
    }

    /** "Clear all": moves every active expense of this tenant to Trash. */
    public ClearExpensesResponse clearAll(ExpenseType type) {
        TenantInfo tenant = TenantContext.require();
        long moved = queryRepository.trashAllActive(clock.instant(), type);
        log.warn("All {} expenses moved to trash tenant={} by user={} count={}",
                type, tenant.tenantId(), tenant.userId(), moved);
        return new ClearExpensesResponse(moved);
    }

    private long daysRemaining(Expense e, Instant now) {
        long seconds = Duration.between(now, e.getTrashedAt().plus(Duration.ofDays(TRASH_RETENTION_DAYS))).getSeconds();
        return Math.max(0, (seconds + 86_399) / 86_400); // round up: "1 day left" until it actually expires
    }

    private void requireOwnerOrAdmin(TenantInfo tenant, Expense expense) {
        if (tenant.role() != Role.TENANT_ADMIN && !tenant.userId().equals(expense.getCreatedBy())) {
            throw ApiException.forbidden("FORBIDDEN", "You can only change expenses you created.");
        }
    }

    /** A missing id, a trashed/deleted one, and an id from another tenant are all simply "not found". */
    private Expense findActive(String id, ExpenseType type) {
        return expenseRepository.findById(id).filter(e -> e.getExpenseType() == type && !e.isTrashed() && !e.isDeleted())
                .orElseThrow(() -> ApiException.notFound("Expense not found."));
    }

    private Expense findInTrash(String id, ExpenseType type) {
        Instant cutoff = clock.instant().minus(Duration.ofDays(TRASH_RETENTION_DAYS));
        return expenseRepository.findById(id)
                .filter(e -> e.getExpenseType() == type && e.isTrashed() && !e.isDeleted()
                        && e.getTrashedAt() != null && e.getTrashedAt().isAfter(cutoff))
                .orElseThrow(() -> ApiException.notFound("Expense not found in Trash."));
    }
}
