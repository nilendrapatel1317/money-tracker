package com.expensetracker.config;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Mongo mongo, Jwt jwt, Cookie cookie, String timezone, Tenant tenant) {

    public record Mongo(String uri, String masterDatabase) {
    }

    public record Jwt(String secret, Duration expiration) {
    }

    public record Cookie(boolean secure) {
    }

    public record Tenant(String databasePrefix) {
    }

    public ZoneId zoneId() {
        return ZoneId.of(timezone);
    }
}
