package com.expensetracker.service;

import com.expensetracker.entity.Role;
import com.expensetracker.entity.Tenant;
import com.expensetracker.entity.TenantStatus;
import com.expensetracker.repository.master.TenantRepository;
import com.expensetracker.repository.tenant.ExpenseQueryRepository;
import com.expensetracker.tenant.TenantContext;
import com.expensetracker.tenant.TenantInfo;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Auto-delete after the retention period: trashed expenses older than 30 days get isDeleted=true
 * (rows are kept in MongoDB). Runs outside any web request, so it binds the tenant context EXPLICITLY for each
 * ACTIVE tenant (database name from the master registry) and always clears it in finally.
 * Reads also hide expired items, so correctness never depends on when this job last ran.
 */
@Service
public class TrashPurgeService {

    private static final Logger log = LoggerFactory.getLogger(TrashPurgeService.class);

    private final TenantRepository tenantRepository;
    private final ExpenseQueryRepository queryRepository;
    private final Clock clock;

    public TrashPurgeService(TenantRepository tenantRepository, ExpenseQueryRepository queryRepository, Clock clock) {
        this.tenantRepository = tenantRepository;
        this.queryRepository = queryRepository;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    public void scheduledPurge() {
        purgeAllTenants();
    }

    /** @return number of expenses marked deleted across all tenants */
    public long purgeAllTenants() {
        long total = 0;
        Instant now = clock.instant();
        Instant cutoff = now.minus(Duration.ofDays(ExpenseService.TRASH_RETENTION_DAYS));
        for (Tenant tenant : tenantRepository.findByStatus(TenantStatus.ACTIVE)) {
            try {
                TenantContext.set(new TenantInfo(tenant.getTenantId(), tenant.getTenantName(),
                        tenant.getDatabaseName(), "system", Role.TENANT_ADMIN));
                long n = queryRepository.markExpiredTrashDeleted(cutoff, now);
                total += n;
                if (n > 0) {
                    log.info("Trash auto-delete tenant={} count={}", tenant.getTenantId(), n);
                }
            } catch (RuntimeException ex) {
                log.error("Trash purge failed for tenant {}", tenant.getTenantId(), ex);
            } finally {
                TenantContext.clear();
            }
        }
        return total;
    }
}
