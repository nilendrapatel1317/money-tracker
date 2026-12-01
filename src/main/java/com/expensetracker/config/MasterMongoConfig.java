package com.expensetracker.config;

import com.mongodb.client.MongoClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

/**
 * MASTER stack: fixed database (expense_master) holding tenants, users and memberships.
 * Only repositories in {@code repository.master} are bound to it, and it never consults the TenantContext.
 */
@Configuration
@EnableMongoRepositories(basePackages = "com.expensetracker.repository.master",
        mongoTemplateRef = "masterMongoTemplate")
public class MasterMongoConfig {

    @Bean
    public MongoDatabaseFactory masterMongoDatabaseFactory(MongoClient mongoClient, AppProperties props) {
        return new SimpleMongoClientDatabaseFactory(mongoClient, props.mongo().masterDatabase());
    }

    @Bean
    public MongoTemplate masterMongoTemplate(@Qualifier("masterMongoDatabaseFactory") MongoDatabaseFactory factory) {
        return new MongoTemplate(factory, MongoConverterSupport.converter(factory));
    }
}
