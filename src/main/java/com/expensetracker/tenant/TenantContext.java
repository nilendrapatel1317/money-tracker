package com.expensetracker.tenant;

import com.expensetracker.exception.TenantContextMissingException;
import java.util.Optional;

/**
 * Holds the validated tenant for the CURRENT request thread.
 * <ul>
 *   <li>Set only by {@link TenantFilter}, after JWT + membership + status validation.</li>
 *   <li>Always cleared in a {@code finally} block by the filter (servlet threads are pooled).</li>
 *   <li>NOT inherited by child/async threads (plain ThreadLocal, not Inheritable): background work that
 *       touches tenant data fails closed with {@link TenantContextMissingException}.</li>
 * </ul>
 */
public final class TenantContext {

    private static final ThreadLocal<TenantInfo> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(TenantInfo info) {
        if (info == null) {
            throw new IllegalArgumentException("TenantInfo must not be null");
        }
        CURRENT.set(info);
    }

    public static Optional<TenantInfo> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static TenantInfo require() {
        TenantInfo info = CURRENT.get();
        if (info == null) {
            throw new TenantContextMissingException("No tenant context bound to the current thread");
        }
        return info;
    }

    public static String requireDatabaseName() {
        return require().databaseName();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
