package com.expensetracker.util;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** Generates unguessable, filesystem/database-safe tenant ids such as {@code tenant_3f9a1c07b2d4}. */
@Component
public class TenantIdGenerator {

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private final SecureRandom random = new SecureRandom();

    public String next() {
        StringBuilder sb = new StringBuilder("tenant_");
        for (int i = 0; i < 12; i++) {
            sb.append(HEX[random.nextInt(HEX.length)]);
        }
        return sb.toString();
    }
}
