package com.expensetracker.tenant;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;

/**
 * Tenant-aware database factory: every {@code MongoTemplate} call resolves its database from the
 * validated {@link TenantContext} at call time, so there is no per-request mutation of shared state.
 * <p>
 * Fails closed: with no tenant context it throws; asking for any database other than the one bound to the
 * current request throws. The master database is NOT reachable through this factory.
 */
public class TenantRoutingMongoDatabaseFactory extends SimpleMongoClientDatabaseFactory {

    /** Never used for real access; the superclass just needs a syntactically valid default name. */
    private static final String UNUSED_DEFAULT = "tenant_routing_unused";

    public TenantRoutingMongoDatabaseFactory(MongoClient client) {
        super(client, UNUSED_DEFAULT);
    }

    @Override
    public MongoDatabase getMongoDatabase() throws DataAccessException {
        return super.getMongoDatabase(TenantContext.requireDatabaseName());
    }

    @Override
    public MongoDatabase getMongoDatabase(String dbName) throws DataAccessException {
        String bound = TenantContext.requireDatabaseName();
        if (!bound.equals(dbName)) {
            throw new IllegalStateException("Refusing access to a database other than the current tenant's");
        }
        return super.getMongoDatabase(bound);
    }
}
