package com.expensetracker.tenant;

import com.expensetracker.config.AppProperties;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Creates and initialises tenant databases. MongoDB creates a database lazily on first write, so we
 * explicitly create the collection and indexes: this both materialises the database and proves it is usable.
 * <p>
 * Operations are idempotent, which makes provisioning retries safe. A tenant database is never dropped here.
 */
@Component
public class TenantDatabaseFactory {

    private static final Logger log = LoggerFactory.getLogger(TenantDatabaseFactory.class);
    public static final String EXPENSES_COLLECTION = "expenses";
    private static final Pattern SAFE_NAME = Pattern.compile("^[a-z0-9_]{1,63}$");

    private final MongoClient mongoClient;
    private final String databasePrefix;

    public TenantDatabaseFactory(MongoClient mongoClient, AppProperties props) {
        this.mongoClient = mongoClient;
        this.databasePrefix = props.tenant().databasePrefix();
    }

    /** Builds the physical database name from a backend-generated tenant id (never from request input). */
    public String databaseNameFor(String tenantId) {
        String suffix = tenantId.startsWith("tenant_") ? tenantId.substring("tenant_".length()) : tenantId;
        String name = databasePrefix + suffix;
        assertSafeName(name);
        return name;
    }

    public void initialize(String databaseName) {
        assertSafeName(databaseName);
        if (!databaseName.startsWith(databasePrefix)) {
            throw new IllegalArgumentException("Tenant database name does not carry the tenant prefix");
        }
        MongoDatabase db = mongoClient.getDatabase(databaseName);
        boolean exists = db.listCollectionNames().into(new java.util.ArrayList<>()).contains(EXPENSES_COLLECTION);
        if (!exists) {
            db.createCollection(EXPENSES_COLLECTION);
        }
        var expenses = db.getCollection(EXPENSES_COLLECTION);
        // Serves "month range + newest first" in one index scan (equality-free range on expenseDate, then sort).
        expenses.createIndex(Indexes.compoundIndex(Indexes.descending("expenseDate"), Indexes.descending("createdAt")),
                new IndexOptions().name("idx_expenseDate_createdAt"));
        // Serves ownership checks / per-user lookups.
        expenses.createIndex(Indexes.ascending("createdBy"), new IndexOptions().name("idx_createdBy"));
        log.info("Initialised tenant database {}", databaseName);
    }

    private static void assertSafeName(String name) {
        if (name == null || !SAFE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Unsafe database name");
        }
    }
}
