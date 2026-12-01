package com.expensetracker.config;

import com.expensetracker.tenant.TenantRoutingMongoDatabaseFactory;
import com.mongodb.client.MongoClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

/**
 * TENANT stack: the database is resolved per call from the validated TenantContext.
 * Only repositories in {@code repository.tenant} are bound to it; the master database is unreachable here.
 */
@Configuration
@EnableMongoRepositories(basePackages = "com.expensetracker.repository.tenant",
        mongoTemplateRef = "tenantMongoTemplate")
public class TenantMongoConfig {

    @Bean
    public MongoDatabaseFactory tenantMongoDatabaseFactory(MongoClient mongoClient) {
        return new TenantRoutingMongoDatabaseFactory(mongoClient);
    }

    @Bean
    public MongoTemplate tenantMongoTemplate(@Qualifier("tenantMongoDatabaseFactory") MongoDatabaseFactory factory) {
        return new MongoTemplate(factory, MongoConverterSupport.converter(factory));
    }
}
