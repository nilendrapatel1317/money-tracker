package com.expensetracker.tenant;

import com.expensetracker.entity.Tenant;
import com.expensetracker.entity.TenantStatus;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantStatusTest {

    private Tenant tenant() {
        return new Tenant("tenant_x", "X", "expense_tenant_x", Instant.now());
    }

    @Test
    void newTenantStartsInProvisioningAndCannotJumpToSuspended() {
        Tenant t = tenant();
        assertThat(t.getStatus()).isEqualTo(TenantStatus.PROVISIONING);
        assertThatThrownBy(() -> t.transitionTo(TenantStatus.SUSPENDED, Instant.now())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void allowedLifecyclePaths() {
        Tenant t = tenant();
        t.transitionTo(TenantStatus.FAILED, Instant.now());
        t.setFailureReason("x");
        t.transitionTo(TenantStatus.PROVISIONING, Instant.now());
        assertThat(t.getFailureReason()).isNull();
        t.transitionTo(TenantStatus.ACTIVE, Instant.now());
        t.transitionTo(TenantStatus.SUSPENDED, Instant.now());
        t.transitionTo(TenantStatus.ACTIVE, Instant.now());
        assertThatThrownBy(() -> t.transitionTo(TenantStatus.FAILED, Instant.now())).isInstanceOf(IllegalStateException.class);
    }
}
