package com.expensetracker.tenant;

import com.expensetracker.entity.Role;
import com.expensetracker.exception.TenantContextMissingException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TenantRoutingMongoDatabaseFactoryTest {

    private final MongoClient client = mock(MongoClient.class);
    private final MongoDatabase dbA = mock(MongoDatabase.class);
    private final TenantRoutingMongoDatabaseFactory factory = new TenantRoutingMongoDatabaseFactory(client);

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    @Test
    void refusesAnyDatabaseAccessWithoutTenantContext() {
        assertThatThrownBy(factory::getMongoDatabase).isInstanceOf(TenantContextMissingException.class);
        assertThatThrownBy(() -> factory.getMongoDatabase("expense_master")).isInstanceOf(TenantContextMissingException.class);
    }

    @Test
    void routesToTheValidatedTenantDatabaseOnly() {
        when(client.getDatabase("expense_tenant_a")).thenReturn(dbA);
        TenantContext.set(new TenantInfo("tenant_a", "A", "expense_tenant_a", "u1", Role.USER));

        assertThat(factory.getMongoDatabase()).isSameAs(dbA);
        // The master DB (or any other tenant's DB) is unreachable through the tenant factory:
        assertThatThrownBy(() -> factory.getMongoDatabase("expense_master")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> factory.getMongoDatabase("expense_tenant_b")).isInstanceOf(IllegalStateException.class);
    }
}
