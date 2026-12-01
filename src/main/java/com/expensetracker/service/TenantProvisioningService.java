package com.expensetracker.service;

import com.expensetracker.entity.Role;
import com.expensetracker.entity.Tenant;
import com.expensetracker.entity.TenantMembership;
import com.expensetracker.entity.TenantStatus;
import com.expensetracker.entity.User;
import com.expensetracker.exception.ApiException;
import com.expensetracker.repository.master.TenantMembershipRepository;
import com.expensetracker.repository.master.TenantRepository;
import com.expensetracker.tenant.TenantDatabaseFactory;
import com.expensetracker.util.TenantIdGenerator;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * Tenant lifecycle: PROVISIONING -> ACTIVE | FAILED (retryable). A tenant only becomes ACTIVE after its
 * database, collection and indexes were created successfully. A failed tenant database is NEVER dropped.
 */
@Service
public class TenantProvisioningService {

    private static final Logger log = LoggerFactory.getLogger(TenantProvisioningService.class);
    private static final int MAX_ID_ATTEMPTS = 5;

    private final TenantRepository tenantRepository;
    private final TenantMembershipRepository membershipRepository;
    private final TenantDatabaseFactory databaseFactory;
    private final TenantIdGenerator idGenerator;
    private final Clock clock;

    public TenantProvisioningService(TenantRepository tenantRepository, TenantMembershipRepository membershipRepository,
                                     TenantDatabaseFactory databaseFactory, TenantIdGenerator idGenerator, Clock clock) {
        this.tenantRepository = tenantRepository;
        this.membershipRepository = membershipRepository;
        this.databaseFactory = databaseFactory;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    /**
     * Step 1-4: registry records only (tenant in PROVISIONING + admin membership).
     * If the membership cannot be stored, the half-created tenant record is removed (compensation).
     * No tenant database exists yet at this point, so nothing in MongoDB data is deleted.
     */
    public Tenant createRecords(User owner, String tenantName) {
        Tenant tenant = saveNewTenant(tenantName.trim());
        try {
            membershipRepository.save(new TenantMembership(owner.getId(), tenant.getTenantId(), Role.TENANT_ADMIN, clock.instant()));
        } catch (RuntimeException ex) {
            log.error("Membership creation failed for tenant {}; removing registry record", tenant.getTenantId(), ex);
            tenantRepository.delete(tenant);
            throw ex;
        }
        return tenant;
    }

    /** Step 5-9: create database/collections/indexes, then (and only then) mark ACTIVE. */
    public Tenant provision(Tenant tenant) {
        try {
            databaseFactory.initialize(tenant.getDatabaseName());
            tenant.transitionTo(TenantStatus.ACTIVE, clock.instant());
            return tenantRepository.save(tenant);
        } catch (Exception ex) {
            log.error("Provisioning failed for tenant {}", tenant.getTenantId(), ex);
            markFailed(tenant.getTenantId(), ex);
            throw ApiException.unavailable("TENANT_PROVISIONING_FAILED",
                    "Your workspace could not be set up. Sign in and retry provisioning, or contact support.");
        }
    }

    /** Retry for a FAILED tenant; only a TENANT_ADMIN of that tenant may do this. */
    public Tenant retry(String tenantId, String userId) {
        Tenant tenant = tenantRepository.findByTenantId(tenantId).orElse(null);
        boolean admin = tenant != null && membershipRepository
                .findByUserIdAndTenantIdAndStatus(userId, tenantId, com.expensetracker.entity.MembershipStatus.ACTIVE)
                .map(m -> m.getRole() == Role.TENANT_ADMIN).orElse(false);
        if (!admin) {
            throw ApiException.forbidden("TENANT_ACCESS_DENIED", "Access to the requested tenant is denied.");
        }
        if (tenant.getStatus() != TenantStatus.FAILED) {
            throw ApiException.conflict("Only a tenant whose provisioning failed can be retried.");
        }
        tenant.transitionTo(TenantStatus.PROVISIONING, clock.instant());
        tenantRepository.save(tenant);
        return provision(tenant);
    }

    private Tenant saveNewTenant(String tenantName) {
        for (int attempt = 1; attempt <= MAX_ID_ATTEMPTS; attempt++) {
            String tenantId = idGenerator.next();
            Tenant tenant = new Tenant(tenantId, tenantName, databaseFactory.databaseNameFor(tenantId), Instant.now(clock));
            try {
                return tenantRepository.save(tenant);
            } catch (DuplicateKeyException dup) {
                log.warn("Tenant id collision on attempt {}", attempt);
            }
        }
        throw ApiException.unavailable("TENANT_ID_GENERATION_FAILED", "Could not allocate a workspace id. Please retry.");
    }

    private void markFailed(String tenantId, Exception cause) {
        try {
            tenantRepository.findByTenantId(tenantId).ifPresent(fresh -> {
                if (fresh.getStatus() == TenantStatus.PROVISIONING) {
                    fresh.transitionTo(TenantStatus.FAILED, clock.instant());
                    // class name only: exception messages may contain connection details
                    fresh.setFailureReason(cause.getClass().getSimpleName());
                    tenantRepository.save(fresh);
                }
            });
        } catch (RuntimeException ex) {
            log.error("Could not record provisioning failure for tenant {}", tenantId, ex);
        }
    }
}
