package com.expensetracker.security;

import com.expensetracker.config.AppProperties;
import com.expensetracker.entity.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-1234";

    private JwtService service(String secret, Clock clock) {
        return new JwtService(new AppProperties(null, new AppProperties.Jwt(secret, Duration.ofMinutes(30)),
                new AppProperties.Cookie(false), "UTC", new AppProperties.Tenant("expense_tenant_")), clock);
    }

    private User user() {
        User u = new User("N", "n@test.com", "hash", Instant.now());
        u.setId("user-1");
        return u;
    }

    @Test
    void roundTripsIdentity() {
        JwtService s = service(SECRET, Clock.systemUTC());
        var principal = s.parse(s.generateToken(user())).orElseThrow();
        assertThat(principal.userId()).isEqualTo("user-1");
        assertThat(principal.email()).isEqualTo("n@test.com");
    }

    @Test
    void rejectsExpiredTokens() {
        Clock past = Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC);
        String old = service(SECRET, past).generateToken(user());
        assertThat(service(SECRET, Clock.systemUTC()).parse(old)).isEmpty();
    }

    @Test
    void rejectsTokensSignedWithAnotherSecretAndGarbage() {
        String forged = service("another-secret-another-secret-another-1", Clock.systemUTC()).generateToken(user());
        JwtService s = service(SECRET, Clock.systemUTC());
        assertThat(s.parse(forged)).isEmpty();
        assertThat(s.parse("garbage")).isEmpty();
        assertThat(s.parse("")).isEmpty();
    }

    @Test
    void refusesToStartWithWeakOrMissingSecret() {
        assertThatThrownBy(() -> service("", Clock.systemUTC())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service("short", Clock.systemUTC())).isInstanceOf(IllegalStateException.class);
    }
}
