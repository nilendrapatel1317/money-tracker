package com.expensetracker.tenant;

import com.expensetracker.entity.Role;
import com.expensetracker.exception.TenantContextMissingException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantContextTest {

    private static final TenantInfo INFO = new TenantInfo("tenant_a", "A", "expense_tenant_a", "u1", Role.TENANT_ADMIN);

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    @Test
    void requireFailsClosedWithoutContext() {
        assertThat(TenantContext.current()).isEmpty();
        assertThatThrownBy(TenantContext::require).isInstanceOf(TenantContextMissingException.class);
        assertThatThrownBy(TenantContext::requireDatabaseName).isInstanceOf(TenantContextMissingException.class);
    }

    @Test
    void setAndClear() {
        TenantContext.set(INFO);
        assertThat(TenantContext.requireDatabaseName()).isEqualTo("expense_tenant_a");
        TenantContext.clear();
        assertThat(TenantContext.current()).isEmpty();
    }

    @Test
    void contextIsNotInheritedByOtherThreads() throws Exception {
        TenantContext.set(INFO);
        AtomicReference<Boolean> visibleInChild = new AtomicReference<>();
        Thread t = new Thread(() -> visibleInChild.set(TenantContext.current().isPresent()));
        t.start();
        t.join();
        assertThat(visibleInChild.get()).isFalse();
    }
}
