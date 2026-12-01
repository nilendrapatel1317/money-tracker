package com.expensetracker.tenant;

import com.expensetracker.config.AppProperties;
import com.mongodb.client.MongoClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class TenantDatabaseFactoryTest {

    private final TenantDatabaseFactory factory = new TenantDatabaseFactory(mock(MongoClient.class),
            new AppProperties(null, null, null, "UTC", new AppProperties.Tenant("expense_tenant_")));

    @Test
    void derivesDatabaseNameFromGeneratedTenantId() {
        assertThat(factory.databaseNameFor("tenant_1001")).isEqualTo("expense_tenant_1001");
    }

    @Test
    void rejectsUnsafeNames() {
        assertThatThrownBy(() -> factory.databaseNameFor("tenant_../../admin")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> factory.databaseNameFor("tenant_a$b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> factory.initialize("expense_master")).isInstanceOf(IllegalArgumentException.class); // wrong prefix
        assertThatThrownBy(() -> factory.initialize("admin")).isInstanceOf(IllegalArgumentException.class);
    }
}
