package com.expensetracker.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

/** Creates the master-database indexes at startup (idempotent). */
@Component
public class MasterIndexInitializer implements ApplicationRunner {

    private final MongoTemplate master;

    public MasterIndexInitializer(@Qualifier("masterMongoTemplate") MongoTemplate master) {
        this.master = master;
    }

    @Override
    public void run(ApplicationArguments args) {
        master.indexOps("tenants").createIndex(new Index().on("tenantId", Sort.Direction.ASC).unique().named("uq_tenantId"));
        master.indexOps("users").createIndex(new Index().on("email", Sort.Direction.ASC).unique().named("uq_email"));
        master.indexOps("tenant_memberships").createIndex(new Index()
                .on("userId", Sort.Direction.ASC).on("tenantId", Sort.Direction.ASC).unique().named("uq_user_tenant"));
        // Supports "list a tenant's members" / cleanup by tenant.
        master.indexOps("tenant_memberships").createIndex(new Index().on("tenantId", Sort.Direction.ASC).named("idx_tenantId"));
    }
}
