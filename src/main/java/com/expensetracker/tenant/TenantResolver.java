package com.expensetracker.tenant;

import com.expensetracker.entity.Tenant;
import com.expensetracker.entity.TenantMembership;
import com.expensetracker.entity.TenantStatus;
import com.expensetracker.exception.ApiException;
import com.expensetracker.security.AuthenticatedUser;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Turns (authenticated user + X-Tenant-ID header) into a validated {@link TenantInfo}, or throws.
 * The header is only a *claim*; it is accepted solely after it is proven against the master registry.
 */
@Component
public class TenantResolver {

    private static final Logger log = LoggerFactory.getLogger(TenantResolver.class);
    private static final Pattern TENANT_ID_FORMAT = Pattern.compile("^[A-Za-z0-9_]{1,64}$");
    private static final String DENIED = "Access to the requested tenant is denied.";

    private final TenantRegistryService registry;

    public TenantResolver(TenantRegistryService registry) {
        this.registry = registry;
    }

    public TenantInfo resolve(AuthenticatedUser user, String tenantIdHeader) {
        if (tenantIdHeader == null || tenantIdHeader.isBlank()) {
            throw ApiException.badRequest("TENANT_ID_MISSING", "The X-Tenant-ID header is required.");
        }
        String tenantId = tenantIdHeader.trim();
        if (!TENANT_ID_FORMAT.matcher(tenantId).matches()) {
            throw ApiException.forbidden("TENANT_ACCESS_DENIED", DENIED);
        }
        // Unknown tenant and "not a member" are indistinguishable to the caller (no tenant enumeration).
        Tenant tenant = registry.findTenant(tenantId).orElse(null);
        TenantMembership membership = tenant == null ? null : registry.findActiveMembership(user.userId(), tenantId).orElse(null);
        if (tenant == null || membership == null) {
            log.warn("Tenant access denied: user={} requestedTenant={}", user.userId(), tenantId);
            throw ApiException.forbidden("TENANT_ACCESS_DENIED", DENIED);
        }
        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            log.warn("Tenant not active: tenant={} status={}", tenantId, tenant.getStatus());
            throw ApiException.forbidden("TENANT_NOT_ACTIVE", "This tenant is not active.");
        }
        return new TenantInfo(tenant.getTenantId(), tenant.getTenantName(), tenant.getDatabaseName(),
                user.userId(), membership.getRole());
    }
}
