package com.expensetracker.config;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** One shared connection pool for the whole MongoDB server; databases are selected per factory. */
@Configuration
public class MongoClientConfig {

    @Bean(destroyMethod = "close")
    public MongoClient mongoClient(AppProperties props) {
        return MongoClients.create(props.mongo().uri());
    }
}
